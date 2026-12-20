const { z } = require('zod');
const { ApiError } = require('../errors');

const option = z.strictObject({
  text: z.string().trim().min(1).max(2000),
  sourceIds: z.array(z.uuid()).min(1).max(100),
});
const idea = z.strictObject({
  topic: z.string().trim().min(1).max(180),
  options: z.array(option).min(1).max(12),
});
const ideas = z.array(idea).min(1).max(100);
const review = z
  .array(
    idea
      .extend({
        choice: z.number().int().min(-2),
        custom: z.string().trim().max(2000).default(''),
      })
      .refine((i) =>
        i.options.length === 1
          ? i.choice === 0
          : i.choice < i.options.length && (i.choice !== -2 || i.custom.length > 0),
      ),
  )
  .min(1)
  .max(100);

function validSources(items, ids) {
  return items.every((i) => i.options.every((o) => o.sourceIds.every((id) => ids.has(id))));
}

function renderReview(items) {
  const value = items
    .map((i) => {
      const text =
        i.choice === -1 ? '**Chưa xác định**' : i.choice === -2 ? i.custom : i.options[i.choice].text;
      return '### ' + i.topic + '\n\n' + text;
    })
    .join('\n\n');
  if (value.length > 40000) throw new ApiError(400, 'MASTER_TOO_LONG', 'Bản tổng hợp quá dài.');
  return value;
}
module.exports = { ideas, review, validSources, renderReview };

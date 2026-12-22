const { z } = require('zod');

const title = z.string().max(300).trim().optional();
const text = (max) => z.string().max(max).trim().min(1);
const turn = z.strictObject({ role: z.enum(['user', 'model']), text: z.string().max(16000).trim() });
const history = z
  .array(turn)
  .max(20)
  .refine((items) => items.reduce((n, item) => n + item.text.length, 0) <= 40000)
  .transform((items) => items.filter((item) => item.text))
  .default([]);

/** Schema cho body của từng API AI. Khóa trùng với tên route: /check, /chat, /summarize, /explain */
const aiSchemas = {
  // App cũ chỉ gửi latex + uncertain. App mới gửi thêm marked (LaTeX có đánh dấu ⟦ký hiệu|xác suất⟧),
  // ảnh mô hình đã nhận (PNG/JPEG base64, nhỏ) và ngữ cảnh (tiêu đề ghi chú).
  check: z.strictObject({
    latex: text(4000),
    uncertain: z.array(z.string().max(100)).max(60).default([]),
    marked: z.string().max(12000).trim().nullish(),
    image: z
      .strictObject({
        mimeType: z.enum(['image/png', 'image/jpeg']),
        data: z
          .string()
          .max(200_000)
          .regex(/^[A-Za-z0-9+/]+={0,2}$/),
      })
      .nullish(),
    context: z.string().max(300).trim().nullish(),
  }),
  chat: z.strictObject({
    message: text(4000),
    history,
    note: z.strictObject({ title, content: z.string().max(20000).optional() }).nullish(),
  }),
  summarize: z.strictObject({
    title,
    content: text(20000),
    style: z.enum(['bullet_points', 'brief', 'study_guide']).default('bullet_points'),
  }),
  explain: z.strictObject({ latex: text(4000), context: z.string().max(200).trim().nullish() }),
};

module.exports = { aiSchemas, history };

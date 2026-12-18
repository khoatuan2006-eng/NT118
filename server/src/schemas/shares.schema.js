const { z } = require('zod');

const noteParams = z.strictObject({ noteId: z.uuid() });
const shareParams = z.strictObject({ noteId: z.uuid(), userUid: z.string().min(1).max(128) });

const shareBody = z.strictObject({
  email: z.string().trim().toLowerCase().pipe(z.email()).pipe(z.string().max(320)),
  role: z.enum(['view', 'edit']).default('view'),
});

module.exports = { noteParams, shareParams, shareBody };

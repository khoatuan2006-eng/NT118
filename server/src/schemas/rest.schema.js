const { z } = require('zod');

/** Schema cho các API REST thư mục / ghi chú / thùng rác (/api/v1/folders, /notes, /trash). */
const uuid = z.uuid();
const millis = z.int().min(0).max(253402300799999);
const colorHex = z.string().regex(/^#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$/);
const folderName = z.string().trim().min(1).max(120);
const nonEmpty = (obj) => Object.keys(obj).length > 0;

const createFolderSchema = z.strictObject({
  id: uuid.optional(), // app sinh sẵn để tạo được khi offline; bỏ trống thì server sinh
  name: folderName,
  colorHex: colorHex.nullable().default(null),
  parentId: uuid.nullable().default(null),
});

const updateFolderSchema = z
  .strictObject({
    name: folderName.optional(),
    colorHex: colorHex.nullable().optional(),
    parentId: uuid.nullable().optional(),
  })
  .refine(nonEmpty);

const deleteFolderQuery = z.strictObject({
  notePolicy: z.enum(['uncategorize', 'trash']).default('uncategorize'),
});

const createNoteSchema = z.strictObject({
  id: uuid.optional(),
  title: z.string().max(500).default(''),
  content: z.string().max(200_000).default(''),
  folderId: uuid.nullable().default(null),
  pinned: z.boolean().default(false),
  reminderAt: millis.nullable().default(null),
});

const updateNoteSchema = z
  .strictObject({
    title: z.string().max(500).optional(),
    content: z.string().max(200_000).optional(),
    folderId: uuid.nullable().optional(),
    pinned: z.boolean().optional(),
    reminderAt: millis.nullable().optional(),
  })
  .refine(nonEmpty);

const limit = z.coerce.number().int().min(1).max(100).default(20);
const cursor = z.string().max(500).optional();

const listNotesQuery = z.strictObject({
  q: z.string().trim().max(200).optional(),
  folderId: z.union([uuid, z.literal('none')]).optional(), // none = "Chưa phân loại"
  pinned: z
    .enum(['true', 'false'])
    .transform((v) => v === 'true')
    .optional(),
  sort: z.enum(['updated', 'created', 'title']).default('updated'),
  cursor,
  limit,
});

const trashQuery = z.strictObject({ cursor, limit });

const folderParams = z.strictObject({ folderId: uuid });
const noteParams = z.strictObject({ noteId: uuid });

module.exports = {
  createFolderSchema,
  updateFolderSchema,
  deleteFolderQuery,
  createNoteSchema,
  updateNoteSchema,
  listNotesQuery,
  trashQuery,
  folderParams,
  noteParams,
};

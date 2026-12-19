const { z } = require('zod');

const uuid = z.uuid();
const millis = z.int().min(0).max(253402300799999); // epoch ms, tới năm 9999
const photoName = z.string().regex(/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.jpg$/);

const noteData = z.strictObject({
  title: z.string().max(500),
  content: z.string().max(200_000),
  folderId: uuid.nullable().default(null),
  pinned: z.boolean().default(false),
  reminderAt: millis.nullable().default(null),
  createdAt: millis,
  updatedAt: millis,
});

const folderData = z.strictObject({
  name: z.string().trim().min(1).max(120),
  colorHex: z
    .string()
    .regex(/^#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$/)
    .nullable()
    .default(null),
  createdAt: millis,
  updatedAt: millis,
});

/**
 * Một thay đổi trên máy. baseVersion = version máy nhận từ server lần gần nhất (0 nếu tạo mới trên máy).
 */
const change = z.discriminatedUnion('kind', [
  z.strictObject({
    kind: z.literal('note'),
    id: uuid,
    baseVersion: z.int().min(0),
    deleted: z.boolean().default(false), // vào thùng rác
    purged: z.boolean().default(false), // xóa vĩnh viễn
    data: noteData,
  }),
  z.strictObject({
    kind: z.literal('folder'),
    id: uuid,
    baseVersion: z.int().min(0),
    deleted: z.boolean().default(false),
    data: folderData,
  }),
]);

const syncBodySchema = z.strictObject({
  since: z.int().min(0), // server_seq lớn nhất máy đã nhận (cursor lần trước), 0 = lấy toàn bộ
  limit: z.int().min(1).max(500).default(200),
  changes: z.array(change).max(100).default([]),
});

const audioName = z.string().regex(/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.m4a$/);

module.exports = { syncBodySchema, photoName, audioName };

// TẠM THỜI: Firestore cho /api/* cũ. Xóa ở Chặng 5.
const { createHash } = require('node:crypto');
const { FieldPath, FieldValue, Timestamp } = require('firebase-admin/firestore');
const { z } = require('zod');
const { ApiError } = require('../errors');

const id = z.string().regex(/^[a-zA-Z0-9_-]{1,128}$/);
const hash = z.string().regex(/^[0-9a-f]{64}$/);
const fields = z
  .strictObject({
    title: z.string(),
    content: z.string(),
    category: z.string(),
    pinned: z.boolean(),
    isDeleted: z.boolean(),
    createdAt: z.int().nonnegative(),
    updatedAt: z.int().nonnegative(),
  })
  .refine((n) => Buffer.byteLength(n.title + n.content + n.category) <= 1023 * 1024);
const noteSchema = fields.safeExtend({ id });
const syncSchema = z.strictObject({ note: noteSchema, baseHash: z.union([z.literal(''), hash]) });
const pageSchema = z
  .strictObject({
    since: z.coerce.number().int().min(0).max(253402300799).optional(),
    after: id.optional(),
    seconds: z.coerce.number().int().nonnegative().optional(),
    nanos: z.coerce.number().int().min(0).max(999999999).optional(),
    limit: z.coerce.number().int().min(1).max(25).default(20),
  })
  .refine((p) =>
    p.since !== undefined && p.after !== undefined
      ? p.seconds !== undefined && p.nanos !== undefined && p.seconds >= p.since && p.seconds <= 253402300799
      : p.seconds === undefined && p.nanos === undefined,
  );

// Same byte order and UTF-8 lengths as NoteMerge.kt, including records created before the API.
function fingerprint(note) {
  const digest = createHash('sha256');
  for (const value of [note.title, note.content, note.category]) {
    const size = Buffer.alloc(4);
    size.writeUInt32BE(Buffer.byteLength(value));
    digest.update(size).update(value);
  }
  const tail = Buffer.alloc(18);
  tail.writeBigInt64BE(BigInt(note.createdAt), 0);
  tail.writeBigInt64BE(BigInt(note.updatedAt), 8);
  tail[16] = Number(note.pinned);
  tail[17] = Number(note.isDeleted);
  return digest.update(tail).digest('hex');
}

function fromDoc(doc) {
  if (!doc.exists) return null;
  const n = doc.data();
  const result = noteSchema.safeParse({
    id: doc.id,
    title: n.title ?? '',
    content: n.content ?? '',
    category: n.category ?? '',
    pinned: n.pinned ?? false,
    isDeleted: n.isDeleted ?? false,
    createdAt: n.createdAt ?? n.updatedAt,
    updatedAt: n.updatedAt,
  });
  if (!result.success) throw new ApiError(422, 'INVALID_RECORD', 'Ghi chú trên máy chủ không hợp lệ.');
  return result.data;
}

async function listNotes(notes, page) {
  const key = FieldPath.documentId();
  const delta = page.since !== undefined;
  let query = delta
    ? notes.where('syncedAt', '>=', new Timestamp(page.since, 0)).orderBy('syncedAt').orderBy(key)
    : notes.orderBy(key);
  if (page.after)
    query = delta
      ? query.startAfter(new Timestamp(page.seconds, page.nanos), page.after)
      : query.startAfter(page.after);
  const snapshot = await query.limit(page.limit).get();
  const items = [];
  let bytes = 0;
  for (const doc of snapshot.docs) {
    const item = fromDoc(doc);
    bytes += Buffer.byteLength(JSON.stringify(item));
    if (items.length && bytes > 2 * 1024 * 1024) break;
    items.push(item);
  }
  let next = null;
  if (items.length < snapshot.size || snapshot.size === page.limit) {
    const last = snapshot.docs[items.length - 1];
    next = { after: last.id };
    if (delta) {
      const time = last.get('syncedAt');
      Object.assign(next, { seconds: time.seconds, nanos: time.nanoseconds });
    }
  }
  // Advance only to the first page read time, never the last page or the phone clock.
  return { items, next, readSeconds: snapshot.readTime.seconds };
}

async function changeNote(notes, noteId, change) {
  const ref = notes.doc(noteId);
  return notes.firestore.runTransaction(async (tx) => {
    const current = fromDoc(await tx.get(ref));
    const revision = current && fingerprint(current);
    const { operation, note, baseHash } = change;
    if (operation === 'sync') {
      if (current && revision === fingerprint(note)) return { note: current, action: 'ADOPT' };
      if (current && revision !== baseHash) {
        return { note: current, action: note.isDeleted ? 'ADOPT' : 'KEEP_BOTH' };
      }
    } else if (operation === 'create') {
      if (current) throw new ApiError(409, 'ALREADY_EXISTS', 'Ghi chú đã tồn tại.');
    } else {
      if (!current) throw new ApiError(404, 'NOT_FOUND', 'Không tìm thấy ghi chú.');
      if (baseHash !== revision) throw new ApiError(409, 'CONFLICT', 'Hãy tải lại phiên bản mới nhất.');
    }
    const saved = note || { ...current, isDeleted: operation === 'delete', updatedAt: Date.now() };
    const { id: ignored, ...data } = saved;
    tx.set(ref, { ...data, syncedAt: FieldValue.serverTimestamp() });
    return { note: saved, action: 'WRITE' };
  });
}

module.exports = {
  id,
  hash,
  fields,
  noteSchema,
  syncSchema,
  pageSchema,
  fingerprint,
  fromDoc,
  listNotes,
  changeNote,
};

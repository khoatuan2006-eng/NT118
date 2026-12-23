const { randomUUID } = require('node:crypto');
const { z } = require('zod');
const { text, list, plain } = require('./definitions/shape');
const { FILLER_WORDS } = require('./search');
const { findRoomPosts, readRoomPosts, roomContext } = require('./rooms');

/**
 * Lớp công cụ của agent. Mỗi công cụ có:
 * - name, description, parameters: khai báo gửi Gemini (function declaration, JSON Schema)
 * - schema: zod kiểm tra lại tham số model gửi lên (model có thể gửi sai)
 * - run(ctx, args): chạy với quyền của ctx.uid. Model không bao giờ tự truyền uid.
 *
 * Quyền đọc: ghi chú của chính người dùng, hoặc ghi chú đang được chia sẻ cho họ (chưa thu hồi).
 * Riêng điều phối viên (ctx.roomIds) còn đọc nội dung phòng mà người dùng mở phòng cũng xem được (rooms.js).
 */

const MAX_NOTE_CHARS = 8000;
const uuid = z.uuid();

// Ghi chú uid được đọc: là chủ, hoặc có lượt chia sẻ còn hiệu lực. $1 luôn là uid.
const READABLE = `n.is_deleted = FALSE AND n.is_purged = FALSE AND (
  n.owner_uid = $1 OR EXISTS (
    SELECT 1 FROM note_shares s WHERE s.note_id = n.id AND s.user_uid = $1 AND s.revoked_at IS NULL))`;

const readNotes = {
  name: 'read_notes',
  description:
    'Đọc toàn văn tối đa 10 ghi chú theo id. Dùng sau search_notes hoặc khi đã biết id. ' +
    'Ghi chú dài bị cắt bớt (truncated = true).',
  parameters: {
    type: 'object',
    properties: {
      noteIds: { type: 'array', items: { type: 'string' }, description: 'Id (UUID) các ghi chú cần đọc' },
    },
    required: ['noteIds'],
  },
  schema: z.strictObject({ noteIds: z.array(uuid).min(1).max(10) }),
  async run(ctx, { noteIds }) {
    const { db, uid } = ctx;
    const ids = [...new Set(noteIds)];
    const res = await db.query(
      `SELECT n.id, n.title, n.content, n.updated_at, n.owner_uid <> $1 AS shared
         FROM notes n WHERE n.id = ANY($2::uuid[]) AND ${READABLE}`,
      [uid, ids],
    );
    const roomPosts = await readRoomPosts(
      ctx,
      ids.filter((id) => ctx.roomIds?.has(id)),
    );
    const found = new Set([...res.rows, ...roomPosts].map((r) => r.id));
    learnIds(ctx, res.rows);
    return {
      notes: res.rows.map((r) => ({
        id: r.id,
        title: r.title,
        content: r.content.slice(0, MAX_NOTE_CHARS),
        truncated: r.content.length > MAX_NOTE_CHARS,
        shared: r.shared,
        updatedAt: r.updated_at.toISOString(),
      })),
      ...(roomPosts.length && { roomPosts }),
      // Không phân biệt "không tồn tại" với "không có quyền", để không lộ ghi chú của người khác.
      notFound: ids.filter((id) => !found.has(id)),
    };
  },
};

/**
 * Tìm theo từ khóa, không phân biệt dấu. Ghi chú chứa đủ mọi từ xếp trước; ghi chú chỉ khớp một phần vẫn được
 * trả về nếu đủ [minHits] từ (mặc định một nửa số từ có nghĩa), vì câu tự nhiên hiếm khi khớp nguyên văn.
 */
async function findNotes(db, uid, query, { folderId, exclude = [], minHits = null, limit = 8 } = {}) {
  const args = [uid, query, FILLER_WORDS, exclude, minHits, limit];
  const folder = folderId ? `AND n.owner_uid = $1 AND n.folder_id = $${args.push(folderId)}` : '';
  const res = await db.query(
    `WITH terms AS (
       SELECT plainto_tsquery('simple', public.immutable_unaccent($2)) AS every_word,
              ARRAY(SELECT ('''' || replace(replace(w, '\\', '\\\\'), '''', '''''') || '''')::tsquery
                      FROM unnest(tsvector_to_array(to_tsvector('simple', public.immutable_unaccent($2)))) w
                     WHERE w <> ALL($3::text[])) AS words)
     SELECT * FROM (
       SELECT n.id, n.title, left(n.content, 240) AS excerpt, n.owner_uid <> $1 AS shared, n.updated_at,
              n.search_vector @@ t.every_word AS exact, cardinality(t.words) AS total,
              (SELECT COUNT(*) FROM unnest(t.words) w WHERE n.search_vector @@ w)::int AS hits,
              (SELECT COALESCE(SUM(ts_rank(n.search_vector, w)), 0) FROM unnest(t.words) w) AS rank
         FROM notes n, terms t
        WHERE ${READABLE} AND n.id <> ALL($4::uuid[]) ${folder}) found
      WHERE exact OR (hits > 0 AND hits >= COALESCE($5::int, CEIL(total / 2.0)))
      ORDER BY exact DESC, hits DESC, rank DESC, updated_at DESC LIMIT $6`,
    args,
  );
  return res.rows;
}

/** Ghi chú cùng chủ đề với các ghi chú nguồn (theo tiêu đề), kèm toàn văn, để đối chiếu mâu thuẫn. */
async function relatedNotes(ctx, noteIds, limit) {
  const { db, uid } = ctx;
  const { rows } = await db.query(
    `SELECT n.title FROM notes n WHERE n.id = ANY($2::uuid[]) AND ${READABLE} AND n.title <> ''`,
    [uid, noteIds],
  );
  const found = new Map();
  for (const { title } of rows.slice(0, 3)) {
    for (const n of await findNotes(db, uid, title, { exclude: noteIds, limit })) found.set(n.id, n);
  }
  const ids = [...found.keys()].slice(0, limit);
  if (!ids.length) return [];
  const { notes } = await readNotes.run(ctx, { noteIds: ids });
  return notes;
}

/**
 * Ghi chú đưa sẵn cho điều phối viên: khớp với yêu cầu, rồi tới các ghi chú sửa gần đây.
 * Bỏ các ghi chú cấu hình (@Memory, @Skill). [noteIds]: người dùng đã chỉ định thì chỉ lấy đúng chúng.
 */
const MAX_FULL_NOTES = 6;
const MAX_FULL_CHARS = 20_000;
const MAX_TITLES = 150;

async function candidateNotes(ctx, request, noteIds = []) {
  const { db, uid } = ctx;
  const brief = (r) => ({ id: r.id, title: r.title, excerpt: r.excerpt, shared: r.shared });
  // Những ghi chú đáng chú ý nhất đưa sẵn toàn văn: câu hỏi thông tin trả lời được ngay trong một lượt.
  const withContent = async (rows) => {
    const top = rows.slice(0, MAX_FULL_NOTES);
    if (!top.length) return () => null;
    const { notes } = await readNotes.run(ctx, { noteIds: top.map((r) => r.id) });
    const full = new Map();
    let left = MAX_FULL_CHARS;
    for (const { id } of top) {
      const note = notes.find((n) => n.id === id);
      if (!note || note.truncated || note.content.length > left) continue;
      left -= note.content.length;
      full.set(id, note.content);
    }
    return (r) => {
      if (!full.has(r.id)) return brief(r);
      return { id: r.id, title: r.title, content: full.get(r.id), shared: r.shared };
    };
  };
  if (noteIds.length) {
    const { rows } = await db.query(
      `SELECT n.id, n.title, left(n.content, 240) AS excerpt, n.owner_uid <> $1 AS shared
         FROM notes n WHERE n.id = ANY($2::uuid[]) AND ${READABLE}`,
      [uid, noteIds],
    );
    learnIds(ctx, rows);
    return { selected: rows.map(await withContent(rows)) };
  }
  const usable = (r) => !/^@(memory|skill)/i.test(r.title.trim());
  const matches = (await findNotes(db, uid, request, { minHits: 1 })).filter(usable);
  const { rows } = await db.query(
    `SELECT n.id, n.title, left(n.content, 240) AS excerpt, n.owner_uid <> $1 AS shared
       FROM notes n WHERE ${READABLE} AND n.id <> ALL($2::uuid[]) AND n.title !~* '^\\s*@(memory|skill)'
      ORDER BY n.updated_at DESC LIMIT 8`,
    [uid, matches.map((r) => r.id)],
  );
  // Các ghi chú còn lại chỉ đưa tiêu đề: đủ để liệt kê không sót và biết cần đọc thêm ghi chú nào.
  const rest = await db.query(
    `SELECT n.id, left(COALESCE(NULLIF(btrim(n.title), ''), n.content), 80) AS title, f.name AS folder,
            COUNT(*) OVER ()::int AS total
       FROM notes n LEFT JOIN folders f ON f.id = n.folder_id AND f.owner_uid = $1 AND f.is_deleted = FALSE
      WHERE ${READABLE} AND n.id <> ALL($2::uuid[]) AND n.title !~* '^\\s*@(memory|skill)'
      ORDER BY n.updated_at DESC LIMIT ${MAX_TITLES}`,
    [uid, [...matches, ...rows].map((r) => r.id)],
  );
  learnIds(ctx, [...matches, ...rows, ...rest.rows]);
  const show = await withContent([...matches, ...rows]);
  // Xếp theo tên để các bài cùng môn đứng cạnh nhau: model gom nhóm ít sót hơn.
  const others = rest.rows
    .map(({ id, title, folder }) => ({ id, title, ...(folder && { folder }) }))
    .sort((x, y) => x.title.localeCompare(y.title, 'vi'));
  const hidden = (rest.rows[0]?.total ?? 0) - others.length;
  // Phòng lỗi thì vẫn trả lời được từ ghi chú.
  const rooms =
    ctx.roomIds &&
    (await roomContext(
      ctx,
      request,
      [...matches, ...rows].map((r) => r.id),
    ).catch((err) => {
      console.error('agent rooms', err.message);
      return null;
    }));
  return {
    matches: matches.map(show),
    recent: rows.map(show),
    ...(others.length && { others }),
    ...(rooms && { rooms }),
    ...(hidden > 0 && {
      notListed: `còn ${hidden} ghi chú cũ hơn không có ở đây; nếu đang liệt kê thì nói cho người dùng biết`,
    }),
  };
}

/** Nhớ id và tiêu đề các ghi chú đã đưa cho model trong run này. */
function learnIds(ctx, rows) {
  ctx.knownIds ??= new Map();
  for (const { id, title } of rows) ctx.knownIds.set(id, title);
}

/**
 * Model nhỏ đôi khi chép sai một ký tự của UUID. Nếu phần đầu (8 ký tự) khớp đúng một id đã đưa cho nó
 * thì hiểu là id đó. Quyền vẫn được kiểm tra trong từng công cụ.
 */
function repairId(ctx, id) {
  if (typeof id !== 'string' || !ctx.knownIds?.size || ctx.knownIds.has(id)) return id;
  const near = [...ctx.knownIds.keys()].filter(
    (known) => known.slice(0, 8) === id.trim().toLowerCase().slice(0, 8),
  );
  return near.length === 1 ? near[0] : id;
}

/**
 * Người dùng không đọc được mã ghi chú: thay id lọt vào câu chữ bằng tiêu đề (id trong các trường noteId giữ nguyên).
 * Mã trong ngoặc, ngay sau tiêu đề, thì chỉ cần bỏ.
 */
function hideIds(ctx, value) {
  if (typeof value === 'string') {
    const titleOf = (id) => {
      const title = ctx.knownIds?.get(repairId(ctx, id.toLowerCase()));
      return title ? `"${title}"` : null;
    };
    const uuidLike = '[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}';
    return value
      .replace(new RegExp(`\\s*\\((?:id:?\\s*)?${uuidLike}\\)`, 'gi'), '')
      .replace(new RegExp(`\\b${uuidLike}\\b`, 'gi'), (id) => titleOf(id) ?? 'ghi chú')
      .replace(/\b(?=[0-9a-f]*\d)[0-9a-f]{8}\b/gi, (id) => titleOf(id) ?? id);
  }
  if (Array.isArray(value)) return value.map((v) => hideIds(ctx, v));
  if (value && typeof value === 'object') {
    return Object.fromEntries(
      Object.entries(value).map(([k, v]) => [k, /ids?$/i.test(k) ? v : hideIds(ctx, v)]),
    );
  }
  return value;
}

const searchNotes = {
  name: 'search_notes',
  description:
    'Tìm ghi chú theo từ khóa (không phân biệt dấu). Trả về tối đa 8 kết quả gồm id, tiêu đề, đoạn trích. ' +
    'Bắt đầu bằng từ khóa ngắn, rộng; dùng read_notes để đọc toàn văn.',
  parameters: {
    type: 'object',
    properties: {
      query: { type: 'string', description: 'Từ khóa, ví dụ "định tuyến OSPF"' },
      folderId: { type: 'string', description: 'Chỉ tìm trong thư mục này của người dùng (không bắt buộc)' },
    },
    required: ['query'],
  },
  schema: z.strictObject({ query: z.string().trim().min(1).max(200), folderId: uuid.optional() }),
  async run(ctx, { query, folderId }) {
    const rows = await findNotes(ctx.db, ctx.uid, query, { folderId });
    learnIds(ctx, rows);
    const roomPosts =
      ctx.roomIds && !folderId ? await findRoomPosts(ctx, query, { exclude: rows.map((r) => r.id) }) : null;
    return {
      results: rows.map((r) => ({ id: r.id, title: r.title, excerpt: r.excerpt, shared: r.shared })),
      ...(roomPosts?.length && { roomPosts }),
    };
  },
};

// Giới hạn đếm theo từng loại: các agent con dùng chung danh sách đề xuất, nhiều việc không được chặn sửa lỗi.
const MAX_EDITS = 5;
const MAX_TASKS = 10; // giao việc và lời nhắc
const countOf = (proposals, ...types) => proposals.filter((p) => types.includes(p.type)).length;

/**
 * Chỉ ĐỀ XUẤT sửa, không ghi vào ghi chú. Đề xuất gom vào ctx.proposals; executor lưu kèm kết quả,
 * người dùng chấp nhận thì app mới áp dụng. Cần quyền sửa (chủ hoặc chia sẻ role edit).
 */
const proposeNoteEdit = {
  name: 'propose_note_edit',
  description:
    'Đề xuất thay một đoạn trong ghi chú (không sửa ngay; người dùng sẽ duyệt). ' +
    'find phải là đoạn chép NGUYÊN VĂN từ ghi chú (đã đọc bằng read_notes) và xuất hiện đúng một lần; ' +
    'replace là đoạn thay thế. Tối đa 5 đề xuất mỗi lần chạy.',
  parameters: {
    type: 'object',
    properties: {
      noteId: { type: 'string', description: 'Id ghi chú cần sửa' },
      find: { type: 'string', description: 'Đoạn nguyên văn cần thay, ngắn nhất mà vẫn duy nhất' },
      replace: { type: 'string', description: 'Đoạn thay thế' },
      reason: { type: 'string', description: 'Vì sao nên sửa, 1 câu' },
    },
    required: ['noteId', 'find', 'replace', 'reason'],
  },
  schema: z.strictObject({
    noteId: uuid,
    find: z.string().min(1).max(2000),
    replace: z.string().max(4000),
    reason: z.string().trim().min(1).max(500),
  }),
  async run({ db, uid, proposals }, { noteId, find, replace, reason }) {
    if (!proposals) return { error: 'Agent này không được đề xuất sửa.' };
    if (countOf(proposals, 'edit') >= MAX_EDITS)
      return { error: `Đã đủ ${MAX_EDITS} đề xuất sửa. Hãy kết thúc.` };
    if (find === replace) return { error: 'replace giống hệt find.' };
    const res = await db.query(
      `SELECT n.content FROM notes n
        WHERE n.id = $2 AND n.is_deleted = FALSE AND n.is_purged = FALSE AND (
          n.owner_uid = $1 OR EXISTS (SELECT 1 FROM note_shares s WHERE s.note_id = n.id
            AND s.user_uid = $1 AND s.revoked_at IS NULL AND s.role = 'edit'))`,
      [uid, noteId],
    );
    if (!res.rows.length) return { error: 'Không có quyền sửa ghi chú này (hoặc không tồn tại).' };
    const count = res.rows[0].content.split(find).length - 1;
    if (count === 0) return { error: 'Không thấy đoạn find trong ghi chú. Chép nguyên văn từ read_notes.' };
    if (count > 1) return { error: `Đoạn find xuất hiện ${count} lần. Lấy đoạn dài hơn cho duy nhất.` };
    // Hai đề xuất trên cùng ghi chú không được chồng vùng, nếu không áp dụng cả hai sẽ hỏng.
    const start = res.rows[0].content.indexOf(find);
    const end = start + find.length;
    if (proposals.some((p) => p.type === 'edit' && p.noteId === noteId && start < p.end && p.start < end)) {
      return { error: 'Đoạn này chồng lên một đề xuất trước.' };
    }
    if (countOf(proposals, 'edit') >= MAX_EDITS) return { error: 'Đã đủ số đề xuất sửa.' };
    const id = String(proposals.length + 1);
    proposals.push({ type: 'edit', id, noteId, find, replace, reason, start, end });
    return { proposed: true, id };
  },
};

// Người có mặt trong ghi chú: chủ và người được chia sẻ còn hiệu lực. $1 uid người gọi, $2 noteId.
async function noteMembers(db, uid, noteId) {
  const res = await db.query(
    `SELECT u.email, u.display_name, CASE WHEN u.uid = n.owner_uid THEN 'owner' ELSE s.role END AS role
       FROM notes n
       JOIN users u ON u.uid = n.owner_uid OR u.uid IN (
         SELECT s2.user_uid FROM note_shares s2 WHERE s2.note_id = n.id AND s2.revoked_at IS NULL)
       LEFT JOIN note_shares s ON s.note_id = n.id AND s.user_uid = u.uid AND s.revoked_at IS NULL
      WHERE n.id = $2 AND ${READABLE}
      ORDER BY (u.uid = n.owner_uid) DESC, u.email`,
    [uid, noteId],
  );
  return res.rows;
}

const listMembers = {
  name: 'list_members',
  description:
    'Liệt kê người có trong ghi chú (chủ và người được chia sẻ) kèm email, để giao việc bằng share_task.',
  parameters: {
    type: 'object',
    properties: { noteId: { type: 'string', description: 'Id ghi chú' } },
    required: ['noteId'],
  },
  schema: z.strictObject({ noteId: uuid }),
  async run({ db, uid }, { noteId }) {
    const rows = await noteMembers(db, uid, noteId);
    if (!rows.length) return { error: 'Không đọc được ghi chú này.' };
    return { members: rows.map((r) => ({ email: r.email, name: r.display_name, role: r.role })) };
  },
};

/** Chung cho công cụ cần duyệt: kiểm tra số lượng và quyền sửa ghi chú. Trả chuỗi lỗi hoặc null. */
async function checkProposal(db, uid, proposals, noteId) {
  if (!proposals) return 'Agent này không được tạo đề xuất.';
  if (countOf(proposals, 'task', 'reminder') >= MAX_TASKS) return 'Đã đủ số đề xuất. Hãy kết thúc.';
  const res = await db.query(
    `SELECT 1 FROM notes n WHERE n.id = $2 AND n.is_deleted = FALSE AND n.is_purged = FALSE AND (
       n.owner_uid = $1 OR EXISTS (SELECT 1 FROM note_shares s WHERE s.note_id = n.id
         AND s.user_uid = $1 AND s.revoked_at IS NULL AND s.role = 'edit'))`,
    [uid, noteId],
  );
  return res.rows.length ? null : 'Không có quyền sửa ghi chú này (hoặc không tồn tại).';
}

/**
 * Hạn "trước X" nghĩa là xong trong ngày X-1. Model đưa ngày X đúng như ghi chú nói và cho biết có chữ
 * "trước" hay không; code tự trừ ngày (model hay tính sai phép trừ này).
 */
function deadline(date, before) {
  if (!before) return date;
  const d = new Date(`${date}T00:00:00Z`);
  d.setUTCDate(d.getUTCDate() - 1);
  return d.toISOString().slice(0, 10);
}

/** Tìm người theo email, hoặc theo tên không phân biệt dấu. Tên trùng nhau thì không đoán. */
function findMember(members, who) {
  if (!who) return null;
  const byEmail = members.find((m) => m.email.toLowerCase() === who.toLowerCase());
  if (byEmail) return byEmail;
  const byName = members.filter((m) => m.display_name && plain(m.display_name) === plain(who));
  return byName.length === 1 ? byName[0] : null;
}

/** Đã có dòng checklist cùng nội dung trong ghi chú chưa (không phân biệt hoa thường, đã tích hay chưa). */
async function taskInNote(db, noteId, task) {
  const res = await db.query('SELECT content FROM notes WHERE id = $1', [noteId]);
  const lines = (res.rows[0]?.content || '').toLowerCase().split('\n');
  const want = task.trim().toLowerCase();
  return lines.some(
    (l) => /^\s*[-*] \[[ xX]\] /.test(l) && l.replace(/^\s*[-*] \[[ x]\] /, '').startsWith(want),
  );
}

/** Giao việc cho một người trong ghi chú. CHỈ đề xuất: người dùng duyệt thì việc mới được ghi vào ghi chú. */
const shareTask = {
  name: 'share_task',
  description:
    'Đề xuất giao một việc cho người có trong ghi chú (xem members hoặc list_members). Người dùng phải duyệt; ' +
    'khi duyệt, việc được ghi vào ghi chú dạng checklist để mọi người cùng thấy.',
  parameters: {
    type: 'object',
    properties: {
      noteId: { type: 'string', description: 'Id ghi chú (biên bản họp, kế hoạch...)' },
      assignee: { type: 'string', description: 'Email hoặc tên người nhận việc, đúng như trong members' },
      task: { type: 'string', description: 'Việc cần làm, ngắn, bắt đầu bằng động từ' },
      date: { type: 'string', description: 'Ngày hạn ghi chú nhắc tới, YYYY-MM-DD (không bắt buộc)' },
      before: { type: 'boolean', description: 'true nếu ghi chú nói "trước <ngày>" (hạn thật là hôm trước)' },
    },
    required: ['noteId', 'assignee', 'task'],
  },
  schema: z.strictObject({
    noteId: uuid,
    assignee: z.string().trim().max(320).default(''), // tra trong danh sách người của ghi chú ở dưới
    task: z.string().trim().min(1).max(300),
    date: z.iso.date().optional(),
    before: z.boolean().optional(),
  }),
  async run({ db, uid, proposals }, { noteId, assignee, task, date, before = false }) {
    const due = date ? deadline(date, before) : null;
    const denied = await checkProposal(db, uid, proposals, noteId);
    if (denied) return { error: denied };
    const members = await noteMembers(db, uid, noteId);
    const member = findMember(members, assignee);
    if (!member) {
      const known = members
        .map((m) => (m.display_name ? `${m.display_name} (${m.email})` : m.email))
        .join(', ');
      return {
        error: `${assignee ? `"${assignee}" không khớp đúng một người` : 'Thiếu assignee'}. assignee phải là một trong: ${known}.`,
      };
    }
    if (await taskInNote(db, noteId, task))
      return { error: 'Việc này đã có trong checklist của ghi chú.', due };
    if (
      proposals.some(
        (p) => p.type === 'task' && p.noteId === noteId && p.task === task && p.email === member.email,
      )
    ) {
      return { error: 'Đã đề xuất việc này rồi.' };
    }
    if (countOf(proposals, 'task', 'reminder') >= MAX_TASKS) return { error: 'Đã đủ số đề xuất.' };
    const id = String(proposals.length + 1);
    proposals.push({
      type: 'task',
      id,
      noteId,
      email: member.email,
      name: member.display_name,
      task,
      due,
    });
    return { proposed: true, id, due, needsApproval: true };
  },
};

/** Nhắc việc cho chính người dùng, gắn với ghi chú. Chỉ đề xuất; app đặt lời nhắc khi người dùng duyệt. */
const createReminder = {
  name: 'create_reminder',
  description:
    'Đề xuất đặt lời nhắc cho chính người dùng: nhắc 08:00 sáng (giờ Việt Nam) vào ngày hạn của việc. ' +
    'Người dùng duyệt thì mới đặt.',
  parameters: {
    type: 'object',
    properties: {
      noteId: { type: 'string', description: 'Id ghi chú gắn lời nhắc' },
      date: { type: 'string', description: 'Ngày ghi chú nhắc tới, YYYY-MM-DD' },
      before: { type: 'boolean', description: 'true nếu ghi chú nói "trước <ngày>" (nhắc hôm trước)' },
      time: { type: 'string', description: 'Giờ nhắc HH:mm nếu ghi chú nói rõ giờ, mặc định 08:00' },
      text: { type: 'string', description: 'Nhắc việc gì' },
    },
    required: ['noteId', 'date', 'text'],
  },
  schema: z.strictObject({
    noteId: uuid,
    date: z.iso.date(),
    before: z.boolean().optional(),
    time: z
      .string()
      .regex(/^([01]\d|2[0-3]):[0-5]\d$/)
      .optional(),
    text: z.string().trim().min(1).max(200),
  }),
  async run(
    { db, uid, proposals, now = Date.now() },
    { noteId, date, before = false, time: hm = '08:00', text },
  ) {
    const denied = await checkProposal(db, uid, proposals, noteId);
    if (denied) return { error: denied };
    const time = Date.parse(`${deadline(date, before)}T${hm}:00+07:00`);
    if (!(time > now)) return { error: 'Thời điểm nhắc phải ở tương lai.' };
    if (time > now + 366 * 24 * 3600 * 1000) return { error: 'Chỉ nhắc trong vòng một năm.' };
    const { rows } = await db.query('SELECT owner_uid, reminder_at FROM notes WHERE id = $1', [noteId]);
    if (rows[0]?.owner_uid === uid && rows[0].reminder_at?.getTime() === time)
      return { error: 'Ghi chú đã có sẵn lời nhắc đúng giờ này, không cần đặt lại.' };
    if (countOf(proposals, 'task', 'reminder') >= MAX_TASKS) return { error: 'Đã đủ số đề xuất.' };
    const id = String(proposals.length + 1);
    proposals.push({ type: 'reminder', id, noteId, at: new Date(time).toISOString(), text });
    return { proposed: true, id, needsApproval: true };
  },
};

const MAX_DELEGATIONS = 3;
const SUBAGENT_PARTS = {
  'hoc-tap': require('./definitions/hoc-tap').wants,
  'kiem-tra': require('./definitions/kiem-tra').wants,
  'thu-ky': require('./definitions/thu-ky').wants,
};
const SUBAGENT_WANTS = Object.fromEntries(
  Object.entries(SUBAGENT_PARTS).map(([agent, parts]) => [agent, Object.keys(parts)]),
);
const SUBAGENTS = Object.keys(SUBAGENT_WANTS);
const WANTS = Object.values(SUBAGENT_WANTS).flat();

/**
 * Điều phối viên giao việc cho một agent con (chỉ một cấp: agent con không có công cụ này).
 * Brief bắt buộc đủ 4 phần theo docs/thiet-ke-subagent.md mục 4.2. Executor chạy agent con qua
 * ctx.delegate với ngân sách chung của run; kết quả trả về là bản cô đọng.
 */
const delegate = {
  name: 'delegate',
  description:
    'Giao một phần việc cho agent con và nhận kết quả cô đọng. Agent: hoc-tap (chỗ chưa hiểu, câu hỏi ôn), ' +
    'kiem-tra (sai, mâu thuẫn, lỗi thời, trùng lặp; đề xuất sửa), thu-ky (biên bản, ' +
    'giao việc, lời nhắc). Không dùng cho câu hỏi thông tin, giải thích, tóm tắt. Mỗi lần chạy tối đa 3 lần giao. Các lần giao độc lập nên gọi cùng một lượt.',
  parameters: {
    type: 'object',
    properties: {
      agent: { type: 'string', enum: SUBAGENTS },
      wants: {
        type: 'array',
        items: { type: 'string', enum: WANTS },
        description:
          'Đúng những thứ người dùng đã yêu cầu, không thêm. ' +
          Object.entries(SUBAGENT_WANTS)
            .map(([agent, keys]) => `${agent}: ${keys.join(' | ')}`)
            .join('; '),
      },
      objective: { type: 'string', description: 'Mục tiêu cụ thể của phần việc này' },
      outputFormat: { type: 'string', description: 'Cần agent con chú trọng trả về gì' },
      noteIds: {
        type: 'array',
        items: { type: 'string' },
        description: 'Id ghi chú nguồn, hoặc id thẻ trong phòng (rooms.posts)',
      },
      boundaries: {
        type: 'string',
        description: 'Không được làm gì, để agent con không làm trùng việc nhau',
      },
    },
    required: ['agent', 'wants', 'objective', 'outputFormat', 'noteIds', 'boundaries'],
  },
  schema: z.strictObject({
    agent: z.enum(SUBAGENTS),
    wants: z.array(z.string()).default([]),
    // Viết dài quá thì cắt, không từ chối: từ chối là mất cả một lượt gọi.
    objective: z.string().trim().min(1).pipe(text(500)),
    outputFormat: text(300),
    noteIds: list(uuid, 10),
    boundaries: text(300),
  }),
  async run(ctx, args) {
    if (!ctx.delegate) return { error: 'Agent này không được giao việc.' };
    const allowed = SUBAGENT_WANTS[args.agent];
    // Chỉ có một lựa chọn thì khỏi hỏi lại; nhiều lựa chọn mà không nói thì không đoán thay người dùng.
    const wants = allowed.length === 1 ? allowed : allowed.filter((key) => args.wants.includes(key));
    if (!wants.length)
      return { error: `wants của ${args.agent} phải gồm ít nhất một trong: ${allowed.join(', ')}.` };
    // Yêu cầu không có chữ nào xin thứ này: hỏi lại model một lần. Vẫn cho qua nếu nó gọi lại, vì người dùng
    // có thể diễn đạt khác những từ đã liệt kê.
    const asked = plain(ctx.request);
    ctx.doubted ??= new Set();
    const unasked = ctx.request
      ? wants.filter((key) => !SUBAGENT_PARTS[args.agent][key].asks.test(asked) && !ctx.doubted.has(key))
      : [];
    if (unasked.length) {
      unasked.forEach((key) => ctx.doubted.add(key));
      const what = unasked.map((key) => `${key} (${SUBAGENT_PARTS[args.agent][key].label})`).join(', ');
      return {
        status: 'refused',
        error:
          `Yêu cầu của người dùng không nhắc tới ${what}. Họ chỉ hỏi thông tin hoặc nhờ liệt kê, tóm tắt thì TỰ TRẢ LỜI từ ghi chú đã có, ` +
          'không giao việc. Chỉ gọi lại delegate nếu chắc chắn họ xin đúng thứ này.',
      };
    }
    // Thẻ của người khác trong phòng chỉ để đọc: lời nhắc và việc giao phải gắn với ghi chú trong sổ.
    const postIds = args.noteIds.filter((id) => ctx.roomIds?.has(id));
    const noteIds = args.noteIds.filter((id) => !postIds.includes(id));
    if (postIds.length && !noteIds.length && wants.every((key) => ['giao_viec', 'loi_nhac'].includes(key))) {
      return {
        status: 'refused',
        error:
          'Nội dung này chỉ có trong phòng, chưa gắn với ghi chú nào của người dùng nên chưa đặt nhắc hay giao việc được. ' +
          'Trả lời thông tin họ cần, rồi nói họ mở buổi đó, bấm "Lưu về sổ" ở thẻ này rồi nhờ lại.',
      };
    }
    ctx.delegations = (ctx.delegations ?? 0) + 1;
    if (ctx.delegations > MAX_DELEGATIONS)
      return { error: `Đã giao đủ ${MAX_DELEGATIONS} lần. Hãy tổng hợp và trả lời.` };
    const result = await ctx.delegate({ ...args, wants, noteIds, postIds });
    // Có gì để app hiện bên dưới câu trả lời không (xem review() của điều phối viên).
    if (result.proposals?.length || result.result?.shownBelow?.length) ctx.delivered = true;
    return result;
  },
};

const { ideas, validSources } = require('../services/session-review');
const { memberNames } = require('../services/spaces.service');
const PAGE_SIZE = 15;

/** Đọc toàn bộ thẻ ghi chú trong một buổi học / cuộc họp mà người dùng là thành viên. */
const readSessionPosts = {
  name: 'read_session_posts',
  description:
    'Đọc một trang thẻ theo thứ tự thời gian, gọi tiếp với offset = nextOffset nếu còn trong một buổi học hoặc cuộc họp ' +
    'theo sessionId, kèm danh sách thành viên và bản tổng hợp hiện tại (nếu có).',
  parameters: {
    type: 'object',
    properties: {
      sessionId: { type: 'string', description: 'Id (UUID) của buổi học hoặc cuộc họp' },
      offset: { type: 'integer', description: 'Bắt đầu bằng 0' },
    },
    required: ['sessionId'],
  },
  schema: z.strictObject({ sessionId: uuid, offset: z.number().int().nonnegative().default(0) }),
  async run(ctx, { sessionId, offset }) {
    const { db, uid } = ctx;
    if (ctx.sessionId && ctx.sessionId !== sessionId) return { error: 'SESSION_NOT_FOUND' };
    const ssRes = await db.query(
      `SELECT ss.id, ss.space_id, ss.title, ss.master_markdown, s.name AS space_name
         FROM space_sessions ss
         JOIN spaces s ON s.id = ss.space_id
         JOIN space_members sm ON sm.space_id = s.id AND sm.user_uid = $1
        WHERE ss.id = $2`,
      [uid, sessionId],
    );
    if (!ssRes.rowCount) return { error: 'SESSION_NOT_FOUND' };
    const ss = ssRes.rows[0];
    const [membersRes, postsRes] = await Promise.all([
      memberNames(db, ss.space_id),
      db.query(
        `SELECT COUNT(*) OVER () AS total, p.id, p.title, p.content, p.visibility,p.revision,p.created_at,
                p.author_uid
           FROM session_sources p
          WHERE p.session_id = $1 AND p.is_deleted = FALSE
          ORDER BY p.created_at, p.id LIMIT $2 OFFSET $3`,
        [sessionId, PAGE_SIZE, offset],
      ),
    ]);
    const total = Number(postsRes.rows[0]?.total ?? 0);
    if (ctx.readSession !== sessionId) {
      ctx.readSession = sessionId;
      ctx.readIds = new Set();
      ctx.readVersions = {};
    }
    // Never pass restricted originals to a user-directed agent or its tool history.
    const restricted = postsRes.rows.filter((p) => p.visibility === 'ai');
    if (restricted.length) {
      if (!ctx.summarizeOnly) return { error: 'Không thể xử lý ghi chú chỉ dùng cho AI.' };
      const reply = await ctx.summarizeOnly(restricted.map((p) => p.content));
      const summaries = z
        .array(z.string().trim().min(1).max(1500))
        .length(restricted.length)
        .parse(JSON.parse(reply.replace(/^```(?:json)?\s*|\s*```$/gi, '')));
      for (const [i, p] of restricted.entries()) {
        if (p.content.trim() === summaries[i] || /(?:photos|audio)\//i.test(summaries[i]))
          return { error: 'Cần diễn giải thay vì sao chép.' };
        p.title = '';
        p.content = summaries[i];
      }
    }
    for (const p of postsRes.rows) {
      ctx.readIds.add(p.id);
      ctx.readVersions[p.id] = String(p.revision ?? 0);
    }
    return {
      total,
      nextOffset: offset + PAGE_SIZE < total ? offset + PAGE_SIZE : null,
      spaceName: ss.space_name,
      sessionTitle: ss.title,
      masterMarkdown: ss.master_markdown,
      members: membersRes.members.map((m) => ({ name: m.displayName, role: m.role })),
      posts: postsRes.rows.map((p) => ({
        id: p.id,
        authorName: membersRes.names.get(p.author_uid) ?? 'Cựu thành viên',
        title: p.title,
        content: p.content,
        summarized: p.visibility === 'ai',
        createdAt: p.created_at.toISOString(),
      })),
    };
  },
};

/** Đề xuất Bản tổng hợp chuẩn (Master Note) cho buổi học/họp kèm danh sách mâu thuẫn. */
const proposeSessionMaster = {
  name: 'propose_session_master',
  description:
    'Đề xuất Bản tổng hợp chuẩn (Master Note) dạng Markdown (công thức bọc $$...$$) cho một buổi học ' +
    'hoặc cuộc họp, kèm danh sách điểm ghi lệch nhau giữa các thành viên (conflicts). Chờ người dùng duyệt.',
  parameters: {
    type: 'object',
    properties: {
      sessionId: { type: 'string', description: 'Id (UUID) buổi học hoặc cuộc họp' },
      masterMarkdown: { type: 'string', description: 'Nội dung tổng hợp chuẩn (Markdown + $$LaTeX$$)' },
      ideas: {
        type: 'array',
        description: 'Từng ý có nguồn. Khi mâu thuẫn, một topic chứa nhiều options.',
        items: {
          type: 'object',
          properties: {
            topic: { type: 'string' },
            options: {
              type: 'array',
              items: {
                type: 'object',
                properties: {
                  text: { type: 'string' },
                  sourceIds: { type: 'array', items: { type: 'string' } },
                },
                required: ['text', 'sourceIds'],
              },
            },
          },
          required: ['topic', 'options'],
        },
      },
      conflicts: {
        type: 'array',
        items: { type: 'string' },
        description: 'Các điểm mâu thuẫn ngày tháng, số liệu, công thức giữa các thành viên (nếu có)',
      },
    },
    required: ['sessionId', 'masterMarkdown', 'ideas'],
  },
  schema: z.strictObject({
    sessionId: uuid,
    masterMarkdown: z.string().trim().min(1).max(20000),
    ideas,
    conflicts: z.array(z.string().max(400)).max(15).default([]),
  }),
  async run(
    { db, uid, proposals, readIds, readVersions, readSession },
    { sessionId, masterMarkdown, conflicts, ideas },
  ) {
    if (readSession !== sessionId || !readIds?.size || !validSources(ideas, readIds))
      return { error: 'Hãy đọc đúng buổi và dùng ID thẻ đã đọc.' };
    if (conflicts.length && !ideas.some((i) => i.options.length > 1))
      return { error: 'Đưa các phương án mâu thuẫn vào options.' };
    if (!proposals) return { error: 'Agent này không được đề xuất bản tổng hợp.' };
    if (proposals.some((p) => p.type === 'session_master')) {
      return { error: 'Đã có một đề xuất bản tổng hợp cho buổi này rồi.' };
    }
    const ssRes = await db.query(
      `SELECT 1 FROM space_sessions ss
         JOIN space_members sm ON sm.space_id = ss.space_id AND sm.user_uid = $1
        WHERE ss.id = $2`,
      [uid, sessionId],
    );
    if (!ssRes.rowCount) return { error: 'SESSION_NOT_FOUND' };
    const id = randomUUID();
    proposals.push({
      type: 'session_master',
      id,
      sessionId,
      masterMarkdown,
      conflicts,
      ideas,
      readIds: [...readIds],
      readVersions,
    });
    return { queued: true, id, needsApproval: true };
  },
};

const TOOLS = Object.fromEntries(
  [
    readNotes,
    searchNotes,
    proposeNoteEdit,
    listMembers,
    shareTask,
    createReminder,
    delegate,
    readSessionPosts,
    proposeSessionMaster,
  ].map((t) => [t.name, t]),
);

/** Khai báo gửi Gemini, chỉ gồm các công cụ agent được phép dùng. */
function declarations(names) {
  return names.map((name) => {
    const { description, parameters } = TOOLS[name];
    return { name, description, parameters };
  });
}

/**
 * Chạy một lời gọi công cụ của model. Không bao giờ ném lỗi: lỗi được trả lại cho model
 * dưới dạng { error } để nó tự xử lý (gọi lại đúng, hoặc báo phần không làm được).
 */
async function execute(call, allowed, ctx) {
  if (!allowed.includes(call.name) || !TOOLS[call.name]) {
    return { ok: false, response: { error: `Công cụ "${call.name}" không được phép dùng.` } };
  }
  const tool = TOOLS[call.name];
  const args = { ...call.args };
  if (args.noteId) args.noteId = repairId(ctx, args.noteId);
  if (Array.isArray(args.noteIds)) args.noteIds = args.noteIds.map((id) => repairId(ctx, id));
  const parsed = tool.schema.safeParse(args);
  if (!parsed.success) {
    const issues = parsed.error.issues.map((i) => `${i.path.join('.') || '(gốc)'}: ${i.message}`);
    return { ok: false, response: { error: `Tham số không hợp lệ: ${issues.join('; ')}` } };
  }
  try {
    const response = await tool.run(ctx, parsed.data);
    if (response?.proposed && response.id) ctx.proposalIds?.add(response.id);
    return { ok: true, response };
  } catch (err) {
    console.error('agent tool', call.name, err);
    return {
      ok: false,
      response: { error: 'Công cụ tạm thời lỗi. Hãy thử lại hoặc báo phần chưa làm được.' },
    };
  }
}

module.exports = { TOOLS, declarations, execute, relatedNotes, candidateNotes, readRoomPosts, hideIds };

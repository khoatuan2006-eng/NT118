const { randomUUID } = require('node:crypto');
const { z } = require('zod');

/**
 * Lớp công cụ của agent. Mỗi công cụ có:
 * - name, description, parameters: khai báo gửi Gemini (function declaration, JSON Schema)
 * - schema: zod kiểm tra lại tham số model gửi lên (model có thể gửi sai)
 * - run(ctx, args): chạy với quyền của ctx.uid. Model không bao giờ tự truyền uid.
 *
 * Quyền đọc: ghi chú của chính người dùng, hoặc ghi chú đang được chia sẻ cho họ (chưa thu hồi).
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
  async run({ db, uid }, { noteIds }) {
    const ids = [...new Set(noteIds)];
    const res = await db.query(
      `SELECT n.id, n.title, n.content, n.updated_at, n.owner_uid <> $1 AS shared
         FROM notes n WHERE n.id = ANY($2::uuid[]) AND ${READABLE}`,
      [uid, ids],
    );
    const found = new Set(res.rows.map((r) => r.id));
    return {
      notes: res.rows.map((r) => ({
        id: r.id,
        title: r.title,
        content: r.content.slice(0, MAX_NOTE_CHARS),
        truncated: r.content.length > MAX_NOTE_CHARS,
        shared: r.shared,
        updatedAt: r.updated_at.toISOString(),
      })),
      // Không phân biệt "không tồn tại" với "không có quyền", để không lộ ghi chú của người khác.
      notFound: ids.filter((id) => !found.has(id)),
    };
  },
};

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
  async run({ db, uid }, { query, folderId }) {
    const args = [uid, query];
    const folder = folderId ? `AND n.owner_uid = $1 AND n.folder_id = $${args.push(folderId)}` : '';
    const res = await db.query(
      `SELECT n.id, n.title, left(n.content, 240) AS excerpt, n.owner_uid <> $1 AS shared,
              ts_rank(n.search_vector, q) AS rank
         FROM notes n, plainto_tsquery('simple', public.immutable_unaccent($2)) q
        WHERE ${READABLE} AND n.search_vector @@ q ${folder}
        ORDER BY rank DESC, n.updated_at DESC LIMIT 8`,
      args,
    );
    return {
      results: res.rows.map((r) => ({ id: r.id, title: r.title, excerpt: r.excerpt, shared: r.shared })),
    };
  },
};

const MAX_PROPOSALS = 5;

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
    if (proposals.length >= MAX_PROPOSALS) return { error: `Đã đủ ${MAX_PROPOSALS} đề xuất. Hãy kết thúc.` };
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
    if (proposals.length >= MAX_PROPOSALS) return { error: 'Đã đủ số đề xuất.' };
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
  if (proposals.length >= MAX_PROPOSALS * 2) return 'Đã đủ số đề xuất. Hãy kết thúc.';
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
    'Đề xuất giao một việc cho người có trong ghi chú (lấy email bằng list_members). Người dùng phải duyệt; ' +
    'khi duyệt, việc được ghi vào ghi chú dạng checklist để mọi người cùng thấy.',
  parameters: {
    type: 'object',
    properties: {
      noteId: { type: 'string', description: 'Id ghi chú (biên bản họp, kế hoạch...)' },
      assigneeEmail: { type: 'string', description: 'Email người nhận việc, phải có trong list_members' },
      task: { type: 'string', description: 'Việc cần làm, ngắn, bắt đầu bằng động từ' },
      date: { type: 'string', description: 'Ngày hạn ghi chú nhắc tới, YYYY-MM-DD (không bắt buộc)' },
      before: { type: 'boolean', description: 'true nếu ghi chú nói "trước <ngày>" (hạn thật là hôm trước)' },
    },
    required: ['noteId', 'assigneeEmail', 'task'],
  },
  schema: z.strictObject({
    noteId: uuid,
    assigneeEmail: z.string().trim().min(3).max(320).includes('@'), // khớp với list_members ở dưới
    task: z.string().trim().min(1).max(300),
    date: z.iso.date().optional(),
    before: z.boolean().optional(),
  }),
  async run({ db, uid, proposals }, { noteId, assigneeEmail, task, date, before = false }) {
    const due = date ? deadline(date, before) : null;
    const denied = await checkProposal(db, uid, proposals, noteId);
    if (denied) return { error: denied };
    const member = (await noteMembers(db, uid, noteId)).find(
      (m) => m.email.toLowerCase() === assigneeEmail.toLowerCase(),
    );
    if (!member) return { error: 'Người này không có trong ghi chú. Dùng list_members để lấy email đúng.' };
    if (await taskInNote(db, noteId, task)) return { error: 'Việc này đã có trong checklist của ghi chú.' };
    if (
      proposals.some(
        (p) => p.type === 'task' && p.noteId === noteId && p.task === task && p.email === member.email,
      )
    ) {
      return { error: 'Đã đề xuất việc này rồi.' };
    }
    if (proposals.length >= MAX_PROPOSALS * 2) return { error: 'Đã đủ số đề xuất.' };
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
    if (proposals.length >= MAX_PROPOSALS * 2) return { error: 'Đã đủ số đề xuất.' };
    const id = String(proposals.length + 1);
    proposals.push({ type: 'reminder', id, noteId, at: new Date(time).toISOString(), text });
    return { proposed: true, id, needsApproval: true };
  },
};

const MAX_DELEGATIONS = 3;
const SUBAGENTS = ['hoc-tap', 'kiem-tra', 'thu-ky'];

/**
 * Điều phối viên giao việc cho một agent con (chỉ một cấp: agent con không có công cụ này).
 * Brief bắt buộc đủ 4 phần theo docs/thiet-ke-subagent.md mục 4.2. Executor chạy agent con qua
 * ctx.delegate với ngân sách chung của run; kết quả trả về là bản cô đọng.
 */
const delegate = {
  name: 'delegate',
  description:
    'Giao một phần việc cho agent con và nhận kết quả cô đọng. Agent: hoc-tap (chỗ chưa hiểu, câu hỏi ôn), ' +
    'kiem-tra (sai, mâu thuẫn, lỗi thời, trùng lặp; đề xuất sửa), thu-ky (tóm tắt biên bản, việc cần làm, ' +
    'giao việc, lời nhắc). Mỗi lần chạy tối đa 3 lần giao. Các lần giao độc lập nên gọi cùng một lượt.',
  parameters: {
    type: 'object',
    properties: {
      agent: { type: 'string', enum: SUBAGENTS },
      objective: { type: 'string', description: 'Mục tiêu cụ thể của phần việc này' },
      outputFormat: { type: 'string', description: 'Cần agent con chú trọng trả về gì' },
      noteIds: {
        type: 'array',
        items: { type: 'string' },
        description: 'Id ghi chú nguồn (từ search_notes)',
      },
      boundaries: {
        type: 'string',
        description: 'Không được làm gì, để agent con không làm trùng việc nhau',
      },
    },
    required: ['agent', 'objective', 'outputFormat', 'noteIds', 'boundaries'],
  },
  schema: z.strictObject({
    agent: z.enum(SUBAGENTS),
    objective: z.string().trim().min(5).max(500),
    outputFormat: z.string().trim().min(3).max(300),
    noteIds: z.array(uuid).max(10),
    boundaries: z.string().trim().min(3).max(300),
  }),
  async run(ctx, args) {
    if (!ctx.delegate) return { error: 'Agent này không được giao việc.' };
    ctx.delegations = (ctx.delegations ?? 0) + 1;
    if (ctx.delegations > MAX_DELEGATIONS)
      return { error: `Đã giao đủ ${MAX_DELEGATIONS} lần. Hãy tổng hợp và trả lời.` };
    return ctx.delegate(args);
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
  const parsed = tool.schema.safeParse(call.args);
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

module.exports = { TOOLS, declarations, execute };

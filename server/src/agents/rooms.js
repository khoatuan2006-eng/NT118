const { FILLER_WORDS } = require('./search');

/**
 * Nội dung phòng cho "Hỏi agent". Quy tắc quyền giống hệt khi người dùng tự mở buổi (getSession): phải đang là
 * thành viên; thấy thẻ cả phòng xem được và bản chung; KHÔNG thấy thẻ "Chỉ góp tổng hợp" (visibility = 'ai') và
 * thẻ riêng tư (session_sources đã loại). $1 luôn là uid.
 */
const VISIBLE = `
  mine AS (
    SELECT ss.id, ss.title AS session, ss.created_at, ss.master_markdown, ss.master_updated_at, s.name AS room
      FROM space_members sm
      JOIN spaces s ON s.id = sm.space_id
      JOIN space_sessions ss ON ss.space_id = s.id
     WHERE sm.user_uid = $1),
  visible AS (
    SELECT p.id, p.author_uid, p.source_note_id, p.title, p.content, p.updated_at,
           m.session, m.room, m.created_at AS session_at
      FROM mine m JOIN session_sources p ON p.session_id = m.id
     WHERE p.visibility IS DISTINCT FROM 'ai'
    UNION ALL
    SELECT m.id, NULL, NULL, 'Bản chung của buổi', m.master_markdown, COALESCE(m.master_updated_at, m.created_at),
           m.session, m.room, m.created_at
      FROM mine m WHERE btrim(m.master_markdown) <> '')`;

const MAX_POSTS = 6;
const MAX_SCANNED = 300;
const MAX_SESSIONS = 40;
const MAX_POST_CHARS = 8000;
const MAX_TOTAL_CHARS = 12_000;

const dateVn = (d) =>
  new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  }).format(d);

/** Thẻ của chính người dùng lấy từ một ghi chú trong sổ thì dùng luôn id ghi chú đó, để còn sửa hay đặt nhắc được. */
function show(ctx, rows) {
  let left = MAX_TOTAL_CHARS;
  return rows.map((r) => {
    const own = r.author_uid === ctx.uid;
    const id = own && r.source_note_id ? r.source_note_id : r.id;
    if (id === r.id) ctx.roomIds.set(id, r.session);
    ctx.knownIds?.set(id, r.title || r.session);
    const room = Math.min(left, MAX_POST_CHARS);
    const content = r.content.slice(0, room);
    left -= content.length;
    return {
      id,
      room: r.room,
      session: r.session,
      sessionDate: dateVn(r.session_at),
      author: r.author_uid ? (own ? 'người dùng' : (r.author ?? 'Cựu thành viên')) : 'cả phòng',
      title: r.title,
      content,
      ...(content.length < r.content.length && { truncated: true }),
    };
  });
}

/** Thẻ khớp với [query], bỏ các ghi chú đã đưa cho model ([exclude]) để không lặp. */
async function findRoomPosts(ctx, query, { exclude = [] } = {}) {
  const { rows } = await ctx.db.query(
    `WITH ${VISIBLE},
     terms AS (
       SELECT ARRAY(SELECT ('''' || replace(replace(w, '\\', '\\\\'), '''', '''''') || '''')::tsquery
                      FROM unnest(tsvector_to_array(to_tsvector('simple', public.immutable_unaccent($2)))) w
                     WHERE w <> ALL($3::text[])) AS words),
     recent AS (
       SELECT v.*, u.display_name AS author,
              to_tsvector('simple', public.immutable_unaccent(
                concat_ws(' ', v.room, v.session, u.display_name, v.title, left(v.content, 20000)))) AS words_in
         FROM visible v LEFT JOIN users u ON u.uid = v.author_uid
        WHERE v.source_note_id IS NULL OR v.source_note_id <> ALL($4::uuid[])
        ORDER BY v.updated_at DESC LIMIT ${MAX_SCANNED}),
     found AS (
       SELECT r.*, (SELECT COUNT(*) FROM unnest(t.words) w WHERE r.words_in @@ w)::int AS hits FROM recent r, terms t)
     SELECT * FROM (SELECT f.*, MAX(hits) OVER () AS best FROM found f) f
      WHERE hits > 0 AND hits * 2 >= best
      ORDER BY hits DESC, updated_at DESC LIMIT ${MAX_POSTS}`,
    [ctx.uid, query, FILLER_WORDS, exclude],
  );
  return show(ctx, rows);
}

/** Đọc lại theo id, kiểm tra quyền từ đầu: người dùng có thể vừa rời phòng, chủ thẻ có thể vừa đổi chế độ. */
async function readRoomPosts(ctx, ids) {
  if (!ids.length) return [];
  const { rows } = await ctx.db.query(
    `WITH ${VISIBLE}
     SELECT v.*, u.display_name AS author FROM visible v LEFT JOIN users u ON u.uid = v.author_uid
      WHERE v.id = ANY($2::uuid[]) ORDER BY v.updated_at DESC LIMIT 10`,
    [ctx.uid, ids],
  );
  return show(ctx, rows);
}

/** Đưa sẵn cho điều phối viên: thẻ khớp yêu cầu và danh sách buổi gần đây. null khi người dùng không ở phòng nào. */
async function roomContext(ctx, request, exclude) {
  const { rows } = await ctx.db.query(
    `WITH ${VISIBLE}
     SELECT m.room, m.session, m.created_at, (SELECT display_name FROM users WHERE uid = $1) AS me
       FROM mine m ORDER BY m.created_at DESC LIMIT ${MAX_SESSIONS}`,
    [ctx.uid],
  );
  if (!rows.length) return null;
  return {
    userName: rows[0].me,
    posts: await findRoomPosts(ctx, request, { exclude }),
    sessions: rows.map((r) => ({ room: r.room, session: r.session, date: dateVn(r.created_at) })),
  };
}

module.exports = { findRoomPosts, readRoomPosts, roomContext };

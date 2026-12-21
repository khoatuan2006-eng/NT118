const { randomUUID } = require('node:crypto');
const { ApiError } = require('../../errors');
const {
  normalizeJoinCode,
  ms,
  generateJoinCode,
  spaceSummaryOut,
  sessionSummaryOut,
  requireMember,
  assertWritableSpace,
} = require('./common');

async function listSpaces(db, uid) {
  const res = await db.query(
    `SELECT s.*, sm.role AS my_role,
            (SELECT json_agg(json_build_object('id', ss.id, 'title', ss.title) ORDER BY ss.created_at DESC)
              FROM space_sessions ss WHERE ss.space_id = s.id AND NOT ss.is_closed
                AND NOT s.is_locked AND NOT s.is_archived) AS open_sessions,
            (SELECT COUNT(*)::int FROM space_members m WHERE m.space_id = s.id) AS member_count,
            (SELECT COUNT(*)::int FROM space_sessions ss WHERE ss.space_id = s.id) AS session_count
       FROM spaces s
       JOIN space_members sm ON sm.space_id = s.id AND sm.user_uid = $1
      ORDER BY s.is_archived ASC, s.updated_at DESC`,
    [uid],
  );
  return { spaces: res.rows.map(spaceSummaryOut) };
}

async function createSpace(client, uid, { name, description }) {
  const id = randomUUID();
  let created;
  for (let attempt = 0; attempt < 8; attempt++) {
    const code = generateJoinCode(6);
    await client.query('SAVEPOINT space_join_code');
    try {
      const res = await client.query(
        `INSERT INTO spaces (id, owner_uid, name, description, join_code)
         VALUES ($1, $2, $3, $4, $5) RETURNING *`,
        [id, uid, name, description, code],
      );
      await client.query('RELEASE SAVEPOINT space_join_code');
      created = res.rows[0];
      break;
    } catch (err) {
      await client.query('ROLLBACK TO SAVEPOINT space_join_code');
      if (err.code !== '23505') throw err;
    }
  }
  if (!created) {
    throw new ApiError(500, 'JOIN_CODE_EXHAUSTED', 'Không tạo được mã phòng. Hãy thử lại.');
  }
  await client.query(`INSERT INTO space_members (space_id, user_uid, role) VALUES ($1, $2, 'host')`, [
    created.id,
    uid,
  ]);
  const firstSessionId = randomUUID();
  await client.query(`INSERT INTO space_sessions (id, space_id, created_by, title) VALUES ($1, $2, $3, $4)`, [
    firstSessionId,
    created.id,
    uid,
    'Buổi 1',
  ]);
  return spaceSummaryOut({
    ...created,
    my_role: 'host',
    member_count: 1,
    session_count: 1,
    open_sessions: [{ id: firstSessionId, title: 'Buổi 1' }],
  });
}

async function joinSpace(client, uid, { joinCode }) {
  const res = await client.query('SELECT * FROM spaces WHERE upper(join_code) = $1', [
    normalizeJoinCode(joinCode),
  ]);
  const space = res.rows[0];
  if (!space) {
    throw new ApiError(404, 'SPACE_NOT_FOUND', 'Không tìm thấy phòng với mã này.');
  }
  assertWritableSpace(space);
  await client.query(
    `INSERT INTO space_members (space_id, user_uid, role) VALUES ($1, $2, 'member')
     ON CONFLICT (space_id, user_uid) DO NOTHING`,
    [space.id, uid],
  );
  const full = await client.query(
    `SELECT s.*, sm.role AS my_role,
            (SELECT COUNT(*)::int FROM space_members m WHERE m.space_id = s.id) AS member_count,
            (SELECT COUNT(*)::int FROM space_sessions ss WHERE ss.space_id = s.id) AS session_count
       FROM spaces s
       JOIN space_members sm ON sm.space_id = s.id AND sm.user_uid = $2
      WHERE s.id = $1`,
    [space.id, uid],
  );
  return spaceSummaryOut(full.rows[0]);
}

async function getSpace(db, uid, spaceId) {
  const space = await requireMember(db, uid, spaceId);
  const membersRes = await db.query(
    `SELECT sm.user_uid, sm.role, sm.joined_at, u.display_name, u.email
       FROM space_members sm
       JOIN users u ON u.uid = sm.user_uid
      WHERE sm.space_id = $1
      ORDER BY (sm.role = 'host') DESC, sm.joined_at ASC`,
    [spaceId],
  );
  const sessionsRes = await db.query(
    `SELECT ss.*,
            (SELECT COUNT(*)::int FROM session_sources p
              WHERE p.session_id = ss.id AND p.is_deleted = FALSE) AS post_count
       FROM space_sessions ss
      WHERE ss.space_id = $1
      ORDER BY ss.created_at DESC`,
    [spaceId],
  );
  return {
    space: spaceSummaryOut({
      ...space,
      member_count: membersRes.rowCount,
      session_count: sessionsRes.rowCount,
    }),
    myRole: space.my_role,
    members: membersRes.rows.map((m) => ({
      uid: m.user_uid,
      displayName: m.display_name,
      email: m.email,
      role: m.role,
      joinedAt: ms(m.joined_at),
    })),
    sessions: sessionsRes.rows.map(sessionSummaryOut),
  };
}

async function updateSpace(client, uid, spaceId, patch) {
  const space = await requireMember(client, uid, spaceId);
  if (space.my_role !== 'host') {
    throw new ApiError(403, 'FORBIDDEN', 'Chỉ chủ phòng mới được chỉnh sửa thông tin phòng.');
  }
  const name = patch.name ?? space.name;
  const description = patch.description ?? space.description;
  const isArchived = patch.isArchived ?? space.is_archived;
  const updated = await client.query(
    `UPDATE spaces SET name = $2, description = $3, is_archived = $4, updated_at = NOW()
      WHERE id = $1 RETURNING *`,
    [spaceId, name, description, isArchived],
  );
  const counts = await client.query(
    `SELECT (SELECT COUNT(*)::int FROM space_members WHERE space_id = $1) AS member_count,
            (SELECT COUNT(*)::int FROM space_sessions WHERE space_id = $1) AS session_count`,
    [spaceId],
  );
  return spaceSummaryOut({ ...updated.rows[0], my_role: space.my_role, ...counts.rows[0] });
}

async function removeMember(client, uid, spaceId, targetUid) {
  const space = await requireMember(client, uid, spaceId);
  const isSelf = targetUid === uid;
  if (!isSelf && space.my_role !== 'host') {
    throw new ApiError(403, 'FORBIDDEN', 'Chỉ chủ phòng mới được mời thành viên rời phòng.');
  }
  const memberRes = await client.query(
    'SELECT role FROM space_members WHERE space_id = $1 AND user_uid = $2',
    [spaceId, targetUid],
  );
  if (!memberRes.rowCount) {
    throw new ApiError(404, 'MEMBER_NOT_FOUND', 'Thành viên không có trong phòng.');
  }
  if (memberRes.rows[0].role === 'host') {
    const others = await client.query(
      `SELECT COUNT(*)::int AS cnt FROM space_members WHERE space_id = $1 AND user_uid <> $2`,
      [spaceId, targetUid],
    );
    const otherHosts = await client.query(
      `SELECT COUNT(*)::int AS cnt FROM space_members
        WHERE space_id = $1 AND user_uid <> $2 AND role = 'host'`,
      [spaceId, targetUid],
    );
    if (others.rows[0].cnt > 0 && otherHosts.rows[0].cnt === 0) {
      throw new ApiError(
        409,
        'LAST_HOST',
        'Bạn là chủ phòng duy nhất. Hãy lưu trữ phòng hoặc xóa thành viên trước khi rời.',
      );
    }
    if (others.rows[0].cnt === 0) {
      await client.query('DELETE FROM spaces WHERE id = $1', [spaceId]);
      return;
    }
  }
  await client.query('DELETE FROM space_members WHERE space_id = $1 AND user_uid = $2', [spaceId, targetUid]);
}

module.exports = {
  listSpaces,
  createSpace,
  joinSpace,
  getSpace,
  updateSpace,
  removeMember,
};

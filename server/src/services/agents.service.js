const { ApiError } = require('../errors');

/**
 * Lưu và đọc run của agent (bảng agent_runs, agent_steps, agent_outputs — migration 005).
 * Mọi hàm đọc đều lọc theo uid: người khác nhận 404 như thể run không tồn tại.
 */

const ms = (d) => (d ? d.getTime() : null);

const runOut = (r) => ({
  id: r.id,
  agent: r.agent,
  entry: r.entry,
  request: r.request,
  noteIds: r.note_ids,
  status: r.status,
  reason: r.reason,
  budget: { used: r.budget_used, limit: r.budget_limit },
  createdAt: ms(r.created_at),
  finishedAt: ms(r.finished_at),
});

const outputOut = (o) => ({
  id: o.id,
  runId: o.run_id,
  agent: o.agent,
  noteId: o.note_id,
  content: o.content,
  status: o.status,
  createdAt: ms(o.created_at),
  decidedAt: ms(o.decided_at),
  approvedIds: o.approved_ids ?? null,
  ...(o.request && { request: o.request }),
});

const runNotFound = () => new ApiError(404, 'RUN_NOT_FOUND', 'Không tìm thấy lần chạy này.');

/**
 * Tạo run nếu người dùng chưa có quá `maxRunning` run đang chạy.
 * Gộp kiểm tra và chèn trong một câu lệnh; hai yêu cầu cùng lúc hiếm khi vượt được giới hạn quá 1.
 */
async function createRun(db, { id, uid, agent, entry, request, noteIds, budgetLimit, maxRunning }) {
  const res = await db.query(
    `INSERT INTO agent_runs (id, uid, agent, entry, request, note_ids, budget_limit)
     SELECT $1::uuid, $2::varchar, $3::varchar, $4::varchar, $5::text, $6::uuid[], $7::int
      WHERE (SELECT COUNT(*) FROM agent_runs WHERE uid = $2::varchar AND status = 'running') < $8::int
     RETURNING *`,
    [id, uid, agent, entry, request, noteIds, budgetLimit, maxRunning],
  );
  if (!res.rowCount) {
    throw new ApiError(
      429,
      'AGENT_BUSY',
      'Bạn đang có quá nhiều yêu cầu agent đang chạy. Hãy chờ chúng xong.',
    );
  }
  return runOut(res.rows[0]);
}

async function addStep(db, runId, seq, payload) {
  await db.query('INSERT INTO agent_steps (run_id, seq, payload) VALUES ($1, $2, $3)', [runId, seq, payload]);
}

async function finishRun(db, runId, { status, reason = null, budgetUsed }) {
  await db.query(
    `UPDATE agent_runs SET status = $2, reason = $3, budget_used = $4, finished_at = NOW()
      WHERE id = $1 AND status = 'running'`,
    [runId, status, reason, budgetUsed],
  );
}

/** Ghi chú uid đọc được trong danh sách ứng viên (theo thứ tự ưu tiên), hoặc null. */
async function firstReadableNote(db, uid, candidates) {
  const ids = [...new Set(candidates.filter((id) => /^[0-9a-f-]{36}$/i.test(String(id))))];
  if (!ids.length) return null;
  const res = await db.query(
    `SELECT n.id FROM notes n
      WHERE n.id = ANY($2::uuid[]) AND n.is_deleted = FALSE AND n.is_purged = FALSE AND (
        n.owner_uid = $1 OR EXISTS (SELECT 1 FROM note_shares s
          WHERE s.note_id = n.id AND s.user_uid = $1 AND s.revoked_at IS NULL))`,
    [uid, ids],
  );
  const ok = new Set(res.rows.map((r) => r.id));
  return ids.find((id) => ok.has(id)) ?? null;
}

async function saveOutput(db, { id, runId, uid, agent, noteId, content }) {
  await db.query(
    `INSERT INTO agent_outputs (id, run_id, uid, agent, note_id, content) VALUES ($1, $2, $3, $4, $5, $6)`,
    [id, runId, uid, agent, noteId, content],
  );
}

/** Đánh dấu run còn 'running' khi máy chủ khởi động là bị gián đoạn (tiến trình cũ đã dừng giữa chừng). */
async function markInterrupted(db) {
  const res = await db.query(
    `UPDATE agent_runs SET status = 'failed', reason = 'interrupted', finished_at = NOW() WHERE status = 'running'`,
  );
  return res.rowCount;
}

async function getRun(db, uid, id) {
  const res = await db.query('SELECT * FROM agent_runs WHERE id = $1 AND uid = $2', [id, uid]);
  if (!res.rowCount) throw runNotFound();
  const [steps, output] = await Promise.all([
    db.query('SELECT seq, payload FROM agent_steps WHERE run_id = $1 ORDER BY seq', [id]),
    db.query('SELECT * FROM agent_outputs WHERE run_id = $1', [id]),
  ]);
  return {
    ...runOut(res.rows[0]),
    steps: steps.rows.map((s) => ({ seq: s.seq, ...s.payload })),
    output: output.rows[0] ? outputOut(output.rows[0]) : null,
  };
}

/** Chỉ đọc trạng thái run (cho SSE), kiểm tra quyền. */
async function getRunStatus(db, uid, id) {
  const res = await db.query('SELECT * FROM agent_runs WHERE id = $1 AND uid = $2', [id, uid]);
  if (!res.rowCount) throw runNotFound();
  return runOut(res.rows[0]);
}

async function listSteps(db, runId, afterSeq = 0) {
  const res = await db.query(
    'SELECT seq, payload FROM agent_steps WHERE run_id = $1 AND seq > $2 ORDER BY seq',
    [runId, afterSeq],
  );
  return res.rows.map((s) => ({ seq: s.seq, ...s.payload }));
}

async function listRuns(db, uid, { limit }) {
  const res = await db.query('SELECT * FROM agent_runs WHERE uid = $1 ORDER BY created_at DESC LIMIT $2', [
    uid,
    limit,
  ]);
  return { runs: res.rows.map(runOut) };
}

/** Kết quả gợi ý (chưa quyết định) của người dùng, lọc theo ghi chú nếu có. */
async function listOutputs(db, uid, { noteId, status }) {
  const args = [uid, status];
  const note = noteId ? `AND o.note_id = $${args.push(noteId)}` : '';
  const res = await db.query(
    `SELECT o.*, r.request FROM agent_outputs o JOIN agent_runs r ON r.id = o.run_id
      WHERE o.uid = $1 AND o.status = $2 ${note} ORDER BY o.created_at DESC LIMIT 20`,
    args,
  );
  return { outputs: res.rows.map(outputOut) };
}

async function decideOutput(db, uid, id, status, approvedIds = null) {
  if (status === 'accepted' && approvedIds?.length) {
    const { rows } = await db.query('SELECT content FROM agent_outputs WHERE id = $1 AND uid = $2', [
      id,
      uid,
    ]);
    if (!rows.length) throw new ApiError(404, 'OUTPUT_NOT_FOUND', 'Không tìm thấy kết quả này.');
    const content = rows[0].content;
    const known = new Set(
      ['edits', 'tasks', 'reminders'].flatMap((k) => (content[k] ?? []).map((p) => p.id)),
    );
    for (const part of content.parts ?? []) {
      if (part.agent !== 'hoc-tap' || part.status !== 'done') continue;
      for (const q of part.output?.questions ?? []) {
        if (q.noteId && q.approvalId) known.add(q.approvalId);
      }
    }
    if (new Set(approvedIds).size !== approvedIds.length || approvedIds.some((id) => !known.has(id))) {
      throw new ApiError(400, 'INVALID_APPROVAL', 'Lựa chọn không thuộc kết quả này hoặc bị lặp.');
    }
  }
  const res = await db.query(
    `UPDATE agent_outputs SET status = $3, decided_at = NOW(), approved_ids = $4::text[]
      WHERE id = $1 AND uid = $2 AND status = 'suggested' RETURNING *`,
    [id, uid, status, status === 'accepted' ? approvedIds : null],
  );
  if (res.rowCount) return outputOut(res.rows[0]);
  const existing = await db.query('SELECT * FROM agent_outputs WHERE id = $1 AND uid = $2', [id, uid]);
  if (!existing.rowCount) throw new ApiError(404, 'OUTPUT_NOT_FOUND', 'Không tìm thấy kết quả này.');
  const row = existing.rows[0];
  const sameSelection =
    status !== 'accepted' ||
    JSON.stringify([...(row.approved_ids ?? [])].sort()) === JSON.stringify([...(approvedIds ?? [])].sort());
  if (row.status === status && sameSelection) return outputOut(row);
  throw new ApiError(409, 'OUTPUT_DECIDED', 'Kết quả này đã được xử lý.');
}

/**
 * Việc được giao cho uid trong một ghi chú: lấy từ kết quả agent thư ký đã được duyệt, chỉ những việc
 * người duyệt đã chọn và đúng email của uid. uid phải đọc được ghi chú (chủ hoặc chia sẻ còn hiệu lực).
 */
async function assignedTasks(db, uid, noteId) {
  const res = await db.query(
    `SELECT o.content, o.approved_ids, o.decided_at, u.email, owner.display_name AS by_name, owner.email AS by_email
       FROM agent_outputs o
       JOIN notes n ON n.id = $2
       JOIN users u ON u.uid = $1
       JOIN users owner ON owner.uid = o.uid
      WHERE o.agent IN ('thu-ky', 'dieu-phoi') AND o.status = 'accepted' AND o.approved_ids IS NOT NULL
        AND n.is_deleted = FALSE AND n.is_purged = FALSE AND (n.owner_uid = $1 OR EXISTS (
          SELECT 1 FROM note_shares s WHERE s.note_id = n.id AND s.user_uid = $1 AND s.revoked_at IS NULL))
        AND o.content->'tasks' @> jsonb_build_array(jsonb_build_object('noteId', $2::text))
      ORDER BY o.decided_at DESC LIMIT 20`,
    [uid, noteId],
  );
  const tasks = res.rows.flatMap((r) =>
    (r.content.tasks || [])
      .filter((t) => t.noteId === noteId && r.approved_ids.includes(t.id))
      .filter((t) => t.email.toLowerCase() === r.email.toLowerCase())
      .map((t) => ({
        task: t.task,
        due: t.due ?? null,
        assignedBy: r.by_name || r.by_email,
        at: r.decided_at.getTime(),
      })),
  );
  return { tasks };
}

module.exports = {
  assignedTasks,
  createRun,
  addStep,
  finishRun,
  firstReadableNote,
  saveOutput,
  markInterrupted,
  getRun,
  getRunStatus,
  listSteps,
  listRuns,
  listOutputs,
  decideOutput,
};

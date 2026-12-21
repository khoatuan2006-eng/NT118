const { randomUUID } = require('node:crypto');
const { ApiError } = require('../../errors');
const { ms } = require('../paging');
const { audit } = require('./common');

// ======================= 5. Giám sát AI & @Skill =======================

/**
 * Khoảng ngày [from, to] theo múi giờ thống kê, mặc định 7 ngày gần nhất, tối đa 92 ngày.
 * Ngày trả về dạng chuỗi YYYY-MM-DD (kiểu DATE của node-postgres đổi sang Date giờ địa phương dễ lệch ngày).
 */
async function rangeBounds(db, { from, to, timezone }) {
  const res = await db.query(
    `SELECT to_char(f, 'YYYY-MM-DD') AS from_day, to_char(t, 'YYYY-MM-DD') AS to_day,
            f::timestamp AT TIME ZONE $3::text AS since, (t + 1)::timestamp AT TIME ZONE $3::text AS until
       FROM (SELECT COALESCE($2::date, (NOW() AT TIME ZONE $3::text)::date) AS t) tt,
            LATERAL (SELECT COALESCE($1::date, tt.t - 6) AS f) ff`,
    [from ?? null, to ?? null, timezone],
  );
  const row = res.rows[0];
  const span = (row.until - row.since) / 86_400_000;
  if (span <= 0 || span > 92) {
    throw new ApiError(400, 'VALIDATION_ERROR', 'Khoảng thời gian phải từ 1 đến 92 ngày (from <= to).');
  }
  return row;
}

async function aiUsage(db, { from, to, action, timezone }) {
  const bounds = await rangeBounds(db, { from, to, timezone });
  // Mỗi truy vấn nhận một mảng tham số riêng: pg chỉ đọc mảng khi thật sự gửi truy vấn đi.
  const base = action ? [bounds.since, bounds.until, action] : [bounds.since, bounds.until];
  const args = (...extra) => [...base, ...extra];
  const scope = (t = '') =>
    `${t}created_at >= $1 AND ${t}created_at < $2 ${action ? `AND ${t}action = $3` : ''}`;
  const n = base.length;
  const [totals, byAction, byStatus, series, tools, users, skills, models] = await Promise.all([
    db.query(
      `SELECT COUNT(*)::int AS calls, COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors,
              COALESCE(AVG(latency_ms), 0)::int AS avg_latency,
              COALESCE(percentile_cont(0.95) WITHIN GROUP (ORDER BY latency_ms), 0)::int AS p95_latency,
              COUNT(DISTINCT user_uid)::int AS users
         FROM ai_usage_logs WHERE ${scope()}`,
      args(),
    ),
    db.query(
      `SELECT action, COUNT(*)::int AS calls, COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors,
              COALESCE(AVG(latency_ms), 0)::int AS avg_latency
         FROM ai_usage_logs WHERE ${scope()} GROUP BY action ORDER BY calls DESC`,
      args(),
    ),
    db.query(
      `SELECT status_code, error_code, COUNT(*)::int AS calls
         FROM ai_usage_logs WHERE ${scope()} GROUP BY status_code, error_code ORDER BY calls DESC`,
      args(),
    ),
    db.query(
      `SELECT to_char(d.day, 'YYYY-MM-DD') AS date, COALESCE(a.calls, 0) AS calls, COALESCE(a.errors, 0) AS errors
         FROM generate_series($${n + 1}::date, $${n + 2}::date, INTERVAL '1 day') AS d(day)
         LEFT JOIN (SELECT (created_at AT TIME ZONE $${n + 3}::text)::date AS day, COUNT(*)::int AS calls,
                           COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors
                      FROM ai_usage_logs WHERE ${scope()} GROUP BY 1) a ON a.day = d.day::date
        ORDER BY d.day`,
      args(bounds.from_day, bounds.to_day, timezone),
    ),
    db.query(
      `SELECT step->>'tool' AS tool, COUNT(*)::int AS calls,
              COUNT(*) FILTER (WHERE (step->>'ok')::boolean IS NOT TRUE)::int AS failures,
              COALESCE(AVG((step->>'ms')::int), 0)::int AS avg_ms
         FROM ai_usage_logs, jsonb_array_elements(tool_steps) AS step
        WHERE ${scope()} GROUP BY 1 ORDER BY calls DESC LIMIT 10`,
      args(),
    ),
    db.query(
      `SELECT l.user_uid, u.email, u.display_name, COUNT(*)::int AS calls,
              COUNT(*) FILTER (WHERE l.status_code >= 400)::int AS errors
         FROM ai_usage_logs l LEFT JOIN users u ON u.uid = l.user_uid
        WHERE l.user_uid IS NOT NULL AND ${scope('l.')}
        GROUP BY l.user_uid, u.email, u.display_name ORDER BY calls DESC LIMIT 10`,
      args(),
    ),
    db.query(
      `SELECT skill_slug, COUNT(*)::int AS calls FROM ai_usage_logs
        WHERE ${scope()} AND skill_slug IS NOT NULL GROUP BY 1 ORDER BY calls DESC LIMIT 20`,
      args(),
    ),
    db.query(
      `SELECT COALESCE(model, '(không rõ)') AS model, COUNT(*)::int AS calls FROM ai_usage_logs
        WHERE ${scope()} GROUP BY 1 ORDER BY calls DESC`,
      args(),
    ),
  ]);
  const t = totals.rows[0];
  return {
    from: bounds.from_day,
    to: bounds.to_day,
    timezone,
    totals: { ...t, errorRate: t.calls ? t.errors / t.calls : 0 },
    byAction: byAction.rows,
    byStatus: byStatus.rows.map((r) => ({
      statusCode: r.status_code,
      errorCode: r.error_code,
      calls: r.calls,
    })),
    series: series.rows,
    topTools: tools.rows,
    topUsers: users.rows.map((u) => ({
      uid: u.user_uid,
      email: u.email,
      displayName: u.display_name,
      calls: u.calls,
      errors: u.errors,
    })),
    skills: skills.rows.map((s) => ({ slug: s.skill_slug, calls: s.calls })),
    models: models.rows,
  };
}

async function quotaStatus(db, gemini, checkModel) {
  const [recent, reachable] = await Promise.all([
    db.query(
      `SELECT COUNT(*)::int AS calls,
              COUNT(*) FILTER (WHERE status_code = 429)::int AS quota_429,
              COUNT(*) FILTER (WHERE status_code = 504)::int AS timeout_504,
              COUNT(*) FILTER (WHERE status_code >= 400)::int AS errors,
              COALESCE(AVG(latency_ms), 0)::int AS avg_latency
         FROM ai_usage_logs WHERE created_at >= NOW() - INTERVAL '60 minutes'`,
    ),
    checkModel ? checkModel().catch(() => ({ ok: false })) : Promise.resolve(null),
  ]);
  return {
    gemini: gemini.status?.() ?? { mock: gemini.mock, model: gemini.model, buckets: [] },
    reachable: reachable ? reachable.ok === true : null,
    lastHour: recent.rows[0],
    checkedAt: Date.now(),
  };
}

const skillOut = (r) => ({
  id: r.id,
  slug: r.slug,
  title: r.title,
  description: r.description,
  promptTemplate: r.prompt_template,
  isActive: r.is_active,
  uses30d: r.uses_30d ?? 0,
  createdAt: ms(r.created_at),
  updatedAt: ms(r.updated_at),
});

async function listSkills(db) {
  const res = await db.query(
    `SELECT s.*, (SELECT COUNT(*)::int FROM ai_usage_logs l
                   WHERE l.skill_slug = s.slug AND l.created_at >= NOW() - INTERVAL '30 days') AS uses_30d
       FROM system_skills s ORDER BY s.is_active DESC, s.title`,
  );
  return { skills: res.rows.map(skillOut) };
}

const slugTaken = (err) => {
  if (err.code === '23505' && err.constraint === 'uq_system_skills_slug') {
    throw new ApiError(409, 'SKILL_SLUG_TAKEN', 'Đã có @Skill dùng slug này.');
  }
  throw err;
};

async function createSkill(client, adminUid, body) {
  const res = await client
    .query(
      `INSERT INTO system_skills (id, slug, title, description, prompt_template, is_active)
       VALUES ($1, $2, $3, $4, $5, $6) RETURNING *`,
      [randomUUID(), body.slug, body.title, body.description, body.promptTemplate, body.isActive],
    )
    .catch(slugTaken);
  await audit(client, adminUid, 'skill.create', 'skill', res.rows[0].id, { slug: body.slug });
  return skillOut(res.rows[0]);
}

async function updateSkill(client, adminUid, skillId, patch) {
  const found = await client.query('SELECT * FROM system_skills WHERE id = $1 FOR UPDATE', [skillId]);
  const row = found.rows[0];
  if (!row) throw new ApiError(404, 'SKILL_NOT_FOUND', 'Không tìm thấy @Skill.');
  const res = await client
    .query(
      `UPDATE system_skills SET slug = $2, title = $3, description = $4, prompt_template = $5, is_active = $6,
              updated_at = NOW()
        WHERE id = $1 RETURNING *`,
      [
        skillId,
        patch.slug ?? row.slug,
        patch.title ?? row.title,
        patch.description ?? row.description,
        patch.promptTemplate ?? row.prompt_template,
        patch.isActive ?? row.is_active,
      ],
    )
    .catch(slugTaken);
  await audit(client, adminUid, 'skill.update', 'skill', skillId, { fields: Object.keys(patch) });
  return skillOut(res.rows[0]);
}

async function deleteSkill(client, adminUid, skillId) {
  const res = await client.query('DELETE FROM system_skills WHERE id = $1 RETURNING slug', [skillId]);
  if (!res.rowCount) throw new ApiError(404, 'SKILL_NOT_FOUND', 'Không tìm thấy @Skill.');
  await audit(client, adminUid, 'skill.delete', 'skill', skillId, { slug: res.rows[0].slug });
}

module.exports = {
  aiUsage,
  quotaStatus,
  listSkills,
  createSkill,
  updateSkill,
  deleteSkill,
};

/**
 * Ghi nhật ký mỗi lần gọi AI vào bảng ai_usage_logs (phục vụ biểu đồ tải AI và bắt tài khoản spam).
 * Ghi kiểu "bắn rồi quên": không chờ, không làm hỏng request nếu ghi lỗi.
 */
function createUsageLogger(db) {
  if (!db) return null;
  return function logUsage({
    uid = null,
    spaceId = null,
    action,
    skillSlug = null,
    model = null,
    toolSteps = [],
    statusCode,
    errorCode = null,
    latencyMs,
  }) {
    db.query(
      `INSERT INTO ai_usage_logs
         (user_uid, space_id, action, skill_slug, model, tool_steps, status_code, error_code, latency_ms)
       VALUES ($1, $2, $3, $4, $5, $6::jsonb, $7, $8, $9)`,
      [
        uid,
        spaceId,
        action,
        skillSlug,
        model ? String(model).slice(0, 80) : null,
        JSON.stringify(toolSteps),
        statusCode,
        errorCode ? String(errorCode).slice(0, 40) : null,
        Math.max(0, Math.round(latencyMs)),
      ],
    ).catch((err) => console.error('[AI log] Không ghi được nhật ký AI:', err.message));
  };
}

module.exports = { createUsageLogger };

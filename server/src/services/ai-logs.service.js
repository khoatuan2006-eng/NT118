const { randomUUID } = require('node:crypto');

/** Ghi nhật ký gọi AI/Agent vào ai_usage_logs; lỗi ghi log không được làm hỏng luồng chính. */
async function logAiUsage(
  db,
  { userUid = null, action, agentId = null, model = null, toolSteps = 0, statusCode = 200, latencyMs = 0 },
) {
  if (!db) return;
  try {
    await db.query(
      `INSERT INTO ai_usage_logs
         (id, user_uid, action, agent_id, model, tool_steps, status_code, latency_ms)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8)`,
      [
        randomUUID(),
        userUid,
        String(action || 'unknown').slice(0, 32),
        agentId ? String(agentId).slice(0, 64) : null,
        model ? String(model).slice(0, 80) : null,
        Math.max(0, Math.min(32767, Math.round(Number(toolSteps) || 0))),
        Math.round(Number(statusCode) || 200),
        Math.max(0, Math.round(Number(latencyMs) || 0)),
      ],
    );
  } catch (err) {
    console.error('[ai_usage_logs]', err.message);
  }
}

module.exports = { logAiUsage };

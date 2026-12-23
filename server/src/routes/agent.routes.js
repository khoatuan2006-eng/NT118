const express = require('express');
const { z } = require('zod');
const limits = require('../config/limits');
const { requireUser, limitRequests } = require('../middleware/access');
const { validate, requireJson } = require('../middleware/validate');
const { ApiError } = require('../errors');
const { AGENTS } = require('../agents');
const { createExecutor } = require('../agents/executor');
const store = require('../services/agents.service');

const runBody = z.strictObject({
  agent: z.enum(Object.keys(AGENTS)),
  request: z.string().trim().min(1).max(2000),
  noteIds: z.array(z.uuid()).max(10).default([]),
  sessionId: z.uuid().optional(),
  skillSlug: z.string().trim().min(1).max(64).optional(),
  skillPrompt: z.string().trim().min(1).max(2000).optional(),
});
const idParams = z.strictObject({ id: z.uuid() });
const listQuery = z.strictObject({ limit: z.coerce.number().int().min(1).max(50).default(20) });
const outputsQuery = z.strictObject({
  noteId: z.uuid().optional(),
  status: z.enum(['suggested', 'accepted', 'dismissed']).default('suggested'),
});
const decideBody = z.strictObject({
  status: z.enum(['accepted', 'dismissed']),
  approvedIds: z.array(z.string().max(10)).max(40).optional(),
});
const assignedQuery = z.strictObject({ noteId: z.uuid() });

const HEARTBEAT_MS = 15_000;

/**
 * Agent (docs/thiet-ke-subagent.md). Run chạy nền; app theo dõi qua SSE hoặc hỏi lại bằng GET.
 * - POST  /api/v1/agent/runs               { agent, request, noteIds? } → 202 run (status running)
 * - GET   /api/v1/agent/runs?limit=        các run gần đây
 * - GET   /api/v1/agent/runs/:id           run kèm các bước và kết quả
 * - GET   /api/v1/agent/runs/:id/events    SSE: event "step" từng bước (phát lại cả bước cũ), "end" khi xong,
 *                                          "wait" { agent, seconds, reason: quota | busy } khi đang chờ Gemini
 * - GET   /api/v1/agent/outputs?noteId=    kết quả gợi ý (mặc định status=suggested)
 * - PATCH /api/v1/agent/outputs/:id        { status: accepted | dismissed, approvedIds? }
 * - GET   /api/v1/agent/assigned?noteId=    việc người khác giao cho mình trong ghi chú (đã duyệt)
 */
function agentRoutes(gemini, { db, tokens, executor } = {}) {
  const router = express.Router();
  const runs = executor ?? (db ? createExecutor({ db, gemini }) : null);
  router.executor = runs;

  const ready = (req, res, next) => {
    if (!db) return next(new ApiError(503, 'DB_UNAVAILABLE', 'Cơ sở dữ liệu chưa sẵn sàng.'));
    next();
  };
  const auth = [limitRequests(limits.agent.perIp), ready, requireUser(tokens?.verifyAccess)];
  // Tạo run tốn lượt gọi Gemini: giới hạn chặt. Đọc thì dùng giới hạn REST thường.
  const startGuard = [...auth, limitRequests(limits.agent.perUidPerMinute, (req) => req.uid)];
  const readGuard = [...auth, limitRequests(limits.rest.perUidPerMinute, (req) => req.uid)];

  async function assertSessionHost(uid, sessionId) {
    if (!sessionId) throw new ApiError(400, 'SESSION_REQUIRED', 'Cần chọn buổi để tổng hợp.');
    const { rows } = await db.query(
      `SELECT sm.role FROM space_sessions ss
         JOIN space_members sm ON sm.space_id = ss.space_id AND sm.user_uid = $1
        WHERE ss.id = $2`,
      [uid, sessionId],
    );
    if (!rows.length) throw new ApiError(404, 'SESSION_NOT_FOUND', 'Không tìm thấy buổi học / họp.');
    if (rows[0].role !== 'host') {
      throw new ApiError(403, 'HOST_ONLY', 'Chỉ chủ phòng mới gọi được Thư ký tổng hợp buổi.');
    }
  }

  router.post(
    '/runs',
    startGuard,
    express.json({ limit: '16kb', inflate: false }),
    requireJson,
    validate(runBody),
    async (req, res) => {
      if (AGENTS[req.valid.body.agent].sessionHostOnly) {
        await assertSessionHost(req.uid, req.valid.body.sessionId);
      }
      const run = await runs.start(req.uid, req.valid.body);
      res.status(202).location(`${req.baseUrl}/runs/${run.id}`).json(run);
    },
  );

  router.get('/runs', readGuard, validate(listQuery, 'query'), async (req, res) => {
    res.json(await store.listRuns(db, req.uid, req.valid.query));
  });

  router.get('/runs/:id', readGuard, validate(idParams, 'params'), async (req, res) => {
    res.json(await store.getRun(db, req.uid, req.valid.params.id));
  });

  router.get('/runs/:id/events', readGuard, validate(idParams, 'params'), async (req, res) => {
    const { id } = req.valid.params;
    await store.getRunStatus(db, req.uid, id); // 404 nếu không phải run của người này

    res.status(200).set({
      'Content-Type': 'text/event-stream; charset=utf-8',
      'Cache-Control': 'no-cache, no-store',
      Connection: 'keep-alive',
      'X-Accel-Buffering': 'no',
    });
    res.flushHeaders();
    const send = (event, data) => res.write(`event: ${event}\ndata: ${JSON.stringify(data)}\n\n`);

    // Theo dõi trước khi đọc DB để không lỡ sự kiện xảy ra giữa chừng; bước trùng bị bỏ theo seq.
    let lastSeq = 0;
    let replaying = true;
    const queued = [];
    let closed = false;
    const close = () => {
      if (closed) return;
      closed = true;
      unsubscribe();
      clearInterval(heartbeat);
      res.end();
    };
    const deliver = (event) => {
      if (event.type === 'step') {
        if (event.step.seq <= lastSeq) return;
        lastSeq = event.step.seq;
        send('step', event.step);
      } else if (event.type === 'wait') {
        send('wait', event.wait);
      } else {
        send('end', { status: event.status, reason: event.reason });
        close();
      }
    };
    const unsubscribe = runs.subscribe(id, (event) => (replaying ? queued.push(event) : deliver(event)));
    const heartbeat = setInterval(() => res.write(': ping\n\n'), HEARTBEAT_MS);
    req.on('close', close);

    try {
      for (const step of await store.listSteps(db, id)) deliver({ type: 'step', step });
      const status = await store.getRunStatus(db, req.uid, id);
      replaying = false;
      const wait = runs.waiting(id);
      if (wait) deliver({ type: 'wait', wait });
      for (const event of queued.splice(0)) deliver(event);
      if (!closed && status.status !== 'running') {
        // Run đã xong trước khi kết nối (hoặc xong trong lúc phát lại): gửi nốt bước còn thiếu rồi kết thúc.
        for (const step of await store.listSteps(db, id, lastSeq)) deliver({ type: 'step', step });
        deliver({ type: 'end', status: status.status, reason: status.reason });
      }
    } catch (err) {
      console.error('agent sse', id, err.message);
      close();
    }
  });

  router.get('/outputs', readGuard, validate(outputsQuery, 'query'), async (req, res) => {
    res.json(await store.listOutputs(db, req.uid, req.valid.query));
  });

  router.patch(
    '/outputs/:id',
    readGuard,
    validate(idParams, 'params'),
    express.json({ limit: '1kb', inflate: false }),
    requireJson,
    validate(decideBody),
    async (req, res) => {
      const { status, approvedIds } = req.valid.body;
      res.json(await store.decideOutput(db, req.uid, req.valid.params.id, status, approvedIds ?? null));
    },
  );

  router.get('/assigned', readGuard, validate(assignedQuery, 'query'), async (req, res) => {
    res.json(await store.assignedTasks(db, req.uid, req.valid.query.noteId));
  });

  router.get('/skills', readGuard, async (req, res) => {
    const found = await db.query(
      `SELECT id, slug, title, description, prompt_template AS "promptTemplate", target_agent AS "targetAgent"
         FROM system_skills
        WHERE is_active = TRUE
        ORDER BY title ASC`,
    );
    res.json({ skills: found.rows });
  });

  return router;
}

module.exports = { agentRoutes };

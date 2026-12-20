const tools = require('./tools');

/**
 * Bộ chạy agent con: vòng lặp function calling của Gemini, có ngân sách lượt gọi và điều kiện dừng.
 * Thiết kế: docs/thiet-ke-subagent.md (mục 5).
 */

/** Ngân sách lượt gọi model của một run, dùng chung cho mọi agent trong run. */
function createBudget(limit) {
  return {
    limit,
    used: 0,
    take() {
      if (this.used >= this.limit) return false;
      this.used++;
      return true;
    },
  };
}

/**
 * Giao việc cho agent con. Theo nguồn thiết kế, brief phải có đủ: mục tiêu, định dạng đầu ra,
 * nguồn, ranh giới. Định dạng đầu ra đã nằm trong prompt của agent nên ở đây không lặp lại.
 */
function briefText({ objective, sources = {}, boundaries, outputFormat }) {
  const lines = [`Mục tiêu: ${objective}`];
  if (outputFormat) lines.push(`Điều phối viên cần: ${outputFormat} (vẫn trả đúng dạng JSON của bạn)`);
  if (sources.sessionId) lines.push(`Buổi học/họp nguồn (sessionId): ${sources.sessionId}`);
  if (sources.skillPrompt) {
    lines.push(`Quy trình @Skill cần tuân theo:\n${String(sources.skillPrompt).slice(0, 2000)}`);
  }
  if (sources.noteIds?.length) lines.push(`Ghi chú nguồn (id): ${sources.noteIds.join(', ')}`);
  else if (!sources.sessionId) lines.push('Ghi chú nguồn: chưa chỉ định, hãy tự tìm bằng search_notes.');
  if (boundaries) lines.push(`Ranh giới: ${boundaries}`);
  return lines.join('\n');
}

/**
 * App chỉ hiển thị công thức trong cặp $$...$$ (xem SYSTEM_PROMPT trong gemini.js). Model đôi khi vẫn viết
 * $...$ đơn, nên đổi sang $$...$$ trong mọi chuỗi của kết quả.
 */
function normalizeLatex(value) {
  if (typeof value === 'string') return value.replace(/(?<!\$)\$(?!\$)([^$\n]+?)\$(?!\$)/g, '$$$$$1$$$$');
  if (Array.isArray(value)) return value.map(normalizeLatex);
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, normalizeLatex(v)]));
  }
  return value;
}

/** Prompt hệ thống; {{today}} thành ngày hiện tại giờ Việt Nam kèm thứ, nối thêm @Memory nếu có. */
function systemFor(def, now = new Date(), memoryText = '') {
  const today = new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    weekday: 'long',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(now);
  const base = def.system.replaceAll('{{today}}', today);
  const cleanMemory = String(memoryText || '').trim();
  if (!cleanMemory) return base;
  return `${base}\n\n- Hồ sơ ghi nhớ cá nhân (@Memory) của người dùng:\n${cleanMemory.slice(0, 2000)}`;
}

/** Lấy khối JSON trong câu trả lời cuối (model đôi khi bọc trong ```json). */
function parseOutput(text, schema) {
  const match = /```(?:json)?\s*([\s\S]*?)```/.exec(text);
  const raw = (match ? match[1] : text).trim();
  const start = raw.indexOf('{');
  const end = raw.lastIndexOf('}');
  if (start < 0 || end < start) return null;
  try {
    const parsed = schema.safeParse(JSON.parse(raw.slice(start, end + 1)));
    return parsed.success ? normalizeLatex(parsed.data) : null;
  } catch {
    return null;
  }
}

/**
 * @param {object} p
 * @param {{generateWithTools: Function}} p.gemini
 * @param {object} p.def định nghĩa agent (agents/definitions/*)
 * @param {object} p.brief { objective, sources, boundaries }
 * @param {{db: object, uid: string}} p.ctx quyền của người dùng chạy agent
 * @param {ReturnType<typeof createBudget>} p.budget
 * @param {(step: object) => void} [p.onStep] báo tiến độ (SSE ở bước sau)
 * @returns {Promise<{status: 'done'|'incomplete', reason?: string, output: object|null, text: string, steps: object[]}>}
 */
async function runAgent({ gemini, def, brief, ctx, budget, onStep = () => {} }) {
  const steps = [];
  const record = (step) => {
    const full = { agent: def.id, ...step };
    steps.push(full);
    onStep(full);
  };
  const declarations = tools.declarations(def.tools);
  const contents = [{ role: 'user', parts: [{ text: briefText(brief) }] }];
  let lastText = '';

  for (let turn = 1; turn <= def.maxTurns; turn++) {
    if (!budget.take()) {
      return { status: 'incomplete', reason: 'budget', output: null, text: lastText, steps };
    }
    const res = await gemini.generateWithTools({
      system: systemFor(def, new Date(), ctx.memoryText),
      contents,
      tools: declarations,
    });
    contents.push(res.content); // giữ nguyên, kể cả thoughtSignature
    lastText = res.text || lastText;
    record({ kind: 'model', turn, calls: res.calls.map((c) => c.name) });

    if (!res.calls.length) {
      const output = parseOutput(res.text, def.output);
      return { status: 'done', output, text: res.text, steps };
    }

    // Các lời gọi trong cùng một lượt độc lập với nhau nên chạy song song.
    const results = await Promise.all(
      res.calls.map(async (call) => {
        const result = await tools.execute(call, def.tools, ctx);
        record({ kind: 'tool', tool: call.name, ok: result.ok });
        return {
          functionResponse: { ...(call.id && { id: call.id }), name: call.name, response: result.response },
        };
      }),
    );
    contents.push({ role: 'user', parts: results });
  }
  return { status: 'incomplete', reason: 'max_turns', output: null, text: lastText, steps };
}

/**
 * Ngân sách cho agent con, trích từ ngân sách chung của run nhưng chừa lại [reserve] lượt
 * để điều phối viên còn gộp kết quả và trả lời.
 */
function childBudget(parent, reserve = 1) {
  return {
    get limit() {
      return parent.limit - reserve;
    },
    get used() {
      return parent.used;
    },
    take: () => parent.used < parent.limit - reserve && parent.take(),
  };
}

module.exports = { runAgent, createBudget, childBudget, briefText, parseOutput, normalizeLatex };

/**
 * Gọi Gemini qua REST API (dùng fetch có sẵn trong Node, không cần SDK).
 * Không có GEMINI_API_KEY thì chạy chế độ thử: trả lời mẫu để app vẫn test được.
 */

const { createQuota, retrySeconds } = require('./services/quota');
const { ApiError } = require('./errors');
const BASE = 'https://generativelanguage.googleapis.com/v1beta';
/** Khóa bị Google từ chối thì nghỉ chừng này rồi mới thử lại. */
const BAD_KEY_SECONDS = 600;

const SYSTEM_PROMPT = `Bạn là trợ lý học tập trong ứng dụng ghi chú NoteCraft, dành cho học sinh, sinh viên.
- Luôn trả lời bằng tiếng Việt, ngắn gọn, rõ ràng, dễ hiểu.
- Định dạng bằng Markdown (tiêu đề ##, danh sách -, **in đậm**).
- MỌI công thức toán đều viết LaTeX trong cặp $$...$$ (kể cả công thức trong dòng). KHÔNG dùng $...$ đơn, \\( \\) hay \\[ \\].
- Nếu câu hỏi dựa trên ghi chú, ưu tiên nội dung ghi chú; nếu ghi chú không đủ thông tin thì nói rõ rồi mới bổ sung kiến thức chung.`;

const GEMINI_MESSAGES = {
  429: ['GEMINI_QUOTA', 'Gemini đã hết hạn mức tạm thời. Hãy thử lại sau.'],
  504: ['GEMINI_TIMEOUT', 'Gemini phản hồi quá chậm. Hãy thử lại.'],
  502: ['GEMINI_ERROR', 'Gemini chưa trả lời được. Hãy thử lại sau.'],
};

class GeminiError extends ApiError {
  constructor(internalMessage, status = 502, { retryAfter, cause, transient = false, empty = false } = {}) {
    const [code, message] = GEMINI_MESSAGES[status] || GEMINI_MESSAGES[502];
    super(
      status in GEMINI_MESSAGES ? status : 502,
      code,
      retryAfter ? `Đã chạm hạn mức Gemini. Thử lại sau ${retryAfter} giây.` : message,
    );
    this.internalMessage = internalMessage;
    if (cause) this.cause = cause;
    this.retryAfter = retryAfter;
    // Lỗi tạm thời (quá tải, mất kết nối, quá chậm): gọi lại sau ít giây thường được.
    this.transient = transient;
    // Gemini nhận yêu cầu nhưng không viết gì: gọi lại y nguyên dễ rỗng tiếp, nên cần nhắc thêm.
    this.empty = empty;
    if (retryAfter) this.headers = { 'Retry-After': String(retryAfter) };
  }
}

/**
 * @param {string} apiKey khóa chính
 * @param {string[]} apiKeys các khóa xoay vòng cùng khóa chính, mỗi khóa một project (hạn mức tính riêng)
 * @param {string} backupKey khóa thay thế khi một khóa bị sai hoặc hết hạn, dùng chung hạn mức với khóa đó
 */
function createGemini({
  apiKey = '',
  apiKeys = [],
  backupKey = '',
  model = 'gemini-3.5-flash-lite',
  fallback,
  limits = {},
  now = Date.now,
} = {}) {
  const slots = [...new Set([apiKey, ...apiKeys].filter(Boolean))].map((key) => ({ key, badUntil: 0 }));
  const mock = !slots.length;
  const models = [...new Set([model, fallback].filter(Boolean))];
  if (models.some((name) => !/^[a-z0-9.-]+$/.test(name))) throw Error('Tên model không hợp lệ');
  const quota = createQuota(models, limits, now, Math.max(1, slots.length));
  const hadSpare = Boolean(backupKey) && !slots.some((slot) => slot.key === backupKey);
  let spare = hadSpare ? backupKey : '';

  /** Gọi Google bằng khóa của slot. Trả { res, badKey }: badKey khi Google từ chối chính khóa đó. */
  async function request(slot, url, options, signal) {
    for (;;) {
      const key = slot.key;
      const res = await fetch(url, {
        ...options,
        signal,
        redirect: 'error',
        headers: { 'Content-Type': 'application/json', 'x-goog-api-key': key },
      });
      if (![400, 401, 403].includes(res.status)) return { res, badKey: false };
      const failure = await res
        .clone()
        .json()
        .catch(() => null);
      const invalid =
        res.status === 401 ||
        Boolean(
          failure?.error?.details?.some((d) => ['API_KEY_INVALID', 'API_KEY_EXPIRED'].includes(d.reason)),
        );
      if (invalid && spare && slot.key === key) {
        slot.key = spare;
        spare = '';
      }
      // Khóa của slot vừa được thay (ở đây hoặc bởi yêu cầu chạy song song): gọi lại bằng khóa mới.
      if (!invalid || slot.key === key) return { res, badKey: invalid || res.status === 403 };
      await res.body?.cancel();
    }
  }

  /**
   * @param {string} prompt câu hỏi/yêu cầu hiện tại
   * @param {{role: 'user'|'model', text: string}[]} history các lượt trước
   * @param {{model?: string}} meta nhận lại tên model đã trả lời (để ghi nhật ký)
   */
  async function generate(prompt, history = [], meta = {}) {
    if (mock) {
      meta.model = 'mock';
      return `**[Chế độ thử: máy chủ chưa có GEMINI_API_KEY]**\n\nMáy chủ đã nhận yêu cầu:\n\n> ${prompt.slice(0, 300).replace(/\n/g, '\n> ')}\n\nVí dụ công thức: $$E = mc^2$$`;
    }

    const contents = [
      ...history.map((h) => ({
        role: h.role === 'model' ? 'model' : 'user',
        parts: [{ text: String(h.text) }],
      })),
      { role: 'user', parts: [{ text: prompt }] },
    ];

    const { data, model: used } = await send({
      systemInstruction: { parts: [{ text: SYSTEM_PROMPT }] },
      contents,
      generationConfig: { temperature: 0.4, maxOutputTokens: 3072 },
    });
    meta.model = used;
    return readText(data);
  }

  /**
   * Gọi generateContent mức thấp (có tools/function calling) cho vòng lặp Agent.
   * Trả { parts, finishReason, model }: parts gồm { text } và/hoặc { functionCall: { name, args } }.
   * Dùng chung hạn mức RPM, model dự phòng và vòng xoay khóa với generate().
   */
  async function generateContent(
    { systemInstruction, contents, tools, toolConfig, generationConfig },
    { timeoutMs = 90000 } = {},
  ) {
    if (mock) throw new GeminiError('Chế độ thử không gọi được Gemini thật');
    const { data, model: used } = await send(
      {
        ...(systemInstruction && { systemInstruction: { parts: [{ text: systemInstruction }] } }),
        contents,
        ...(tools && { tools }),
        ...(toolConfig && { toolConfig }),
        generationConfig: { temperature: 0.3, maxOutputTokens: 4096, ...generationConfig },
      },
      timeoutMs,
    );
    const candidate = data.candidates?.[0];
    const parts = candidate?.content?.parts || [];
    if (!parts.length) {
      const reason = data.promptFeedback?.blockReason || candidate?.finishReason || 'không rõ';
      throw new GeminiError(`Gemini không trả lời (lý do: ${reason})`);
    }
    return { parts, finishReason: candidate.finishReason ?? null, model: used };
  }

  /**
   * Gửi một body generateContent. Hết hạn mức hoặc khóa hỏng thì sang khóa khác, model quá tải thì sang
   * model dự phòng. Trả { data, model }.
   */
  async function send(payload, timeoutMs = 90000, firstAttemptMs = 35000) {
    const body = JSON.stringify(payload);
    const total = AbortSignal.timeout(timeoutMs);
    const tried = new Set();
    let failed;
    for (;;) {
      const { bucket, wait } = quota.reserve(tried);
      if (!bucket) {
        if (failed && failed.status !== 429) throw failed;
        if (slots.every((slot) => slot.badUntil > now()))
          throw new GeminiError('Mọi khóa Gemini đều bị từ chối');
        throw new GeminiError('Hết hạn mức tạm thời', 429, { retryAfter: wait });
      }
      const first = !tried.size;
      tried.add(bucket);
      const slot = slots[bucket.key];
      let res, badKey, data;
      try {
        const signal =
          first && models.length > 1 ? AbortSignal.any([total, AbortSignal.timeout(firstAttemptMs)]) : total;
        ({ res, badKey } = await request(
          slot,
          BASE + '/models/' + bucket.model + ':generateContent',
          { method: 'POST', body },
          signal,
        ));
        data = await res.json().catch((error) => {
          if (signal.aborted) throw error;
          return {};
        });
      } catch (error) {
        if (!['TimeoutError', 'AbortError'].includes(error.name))
          throw new GeminiError(`Lỗi kết nối Gemini: ${error.message}`, 502, {
            cause: error,
            transient: true,
          });
        failed = new GeminiError('Gemini phản hồi chậm', 504, { transient: true });
        quota.pause(bucket, 10, 'model');
        if (total.aborted) throw failed;
        continue;
      }
      if (res.ok) return { data, model: bucket.model };
      if (res.status === 429) {
        const violations = data?.error?.details?.flatMap((d) => d.violations || []) || [];
        const scoped =
          violations.length > 0 &&
          violations.every((v) => v.quotaDimensions?.model && /perminute/i.test(v.quotaId || ''));
        const seconds = retrySeconds(res, data);
        quota.pause(bucket, seconds, scoped ? 'bucket' : 'key');
        failed = new GeminiError('Hết hạn mức Gemini', 429, { retryAfter: seconds });
      } else if ([502, 503, 504].includes(res.status)) {
        // Quá tải thường hết sau vài giây, nên chỉ nghỉ ngắn nếu Gemini không nói rõ phải chờ bao lâu.
        quota.pause(bucket, retrySeconds(res, data, 10), 'model');
        failed = new GeminiError('Model tạm thời không khả dụng', res.status === 504 ? 504 : 502, {
          transient: true,
        });
      } else if (badKey && slots.length > 1) {
        slot.badUntil = now() + BAD_KEY_SECONDS * 1000;
        quota.pause(bucket, BAD_KEY_SECONDS, 'key');
        failed ??= new GeminiError('Khóa Gemini bị từ chối');
      } else {
        throw new GeminiError('Gemini từ chối yêu cầu');
      }
    }
  }

  /**
   * Một lượt trong vòng lặp gọi công cụ (function calling) của agent.
   * `contents` là toàn bộ lịch sử Gemini: người gọi phải đẩy lại nguyên `content` trả về
   * (kể cả thoughtSignature), nếu không lượt sau Gemini 3 trả 400.
   * `final`: lượt cuối, model không được gọi công cụ nữa mà phải trả lời. `force`: buộc gọi đúng công cụ này.
   * @param {{system: string, contents: object[], tools: {name: string, description: string, parameters: object}[], final?: boolean, force?: string|null}} input
   * @returns {Promise<{content: object, calls: {id?: string, name: string, args: object}[], text: string}>}
   */
  async function generateWithTools({ system, contents, tools, final = false, force = null }) {
    if (mock) {
      const text = '**[Chế độ thử: máy chủ chưa có GEMINI_API_KEY]** Agent chưa gọi được Gemini.';
      return { content: { role: 'model', parts: [{ text }] }, calls: [], text };
    }
    const { data, model: used } = await send(
      {
        systemInstruction: { parts: [{ text: system }] },
        contents,
        tools: [{ functionDeclarations: tools }],
        toolConfig: {
          functionCallingConfig: force
            ? { mode: 'ANY', allowedFunctionNames: [force] }
            : { mode: final ? 'NONE' : 'AUTO' },
        },
        generationConfig: { temperature: 0.3, maxOutputTokens: 8192 },
      },
      // Một lượt của agent thường xong trong vài giây: quá 15 giây là bị treo, chuyển model dự phòng luôn.
      40000,
      15000,
    );
    const content = data.candidates?.[0]?.content;
    const parts = content?.parts || [];
    const calls = parts
      .filter((p) => p.functionCall)
      .map((p) => ({ id: p.functionCall.id, name: p.functionCall.name, args: p.functionCall.args || {} }));
    const text = parts
      .filter((p) => p.text && !p.thought)
      .map((p) => p.text)
      .join('')
      .trim();
    if (!calls.length && !text) readText(data); // ném lỗi kèm lý do Gemini không trả lời
    return { content: { role: 'model', parts }, calls, text, model: used };
  }

  function readText(data) {
    const text = (data.candidates?.[0]?.content?.parts || [])
      .map((p) => p.text || '')
      .join('')
      .trim();
    if (!text) {
      const reason = data.promptFeedback?.blockReason || data.candidates?.[0]?.finishReason || 'không rõ';
      // Model đôi khi kết thúc bình thường mà không viết gì, hoặc viết hỏng lời gọi công cụ: gọi lại là được.
      // Bị chặn nội dung (SAFETY…) hay hết độ dài thì gọi lại cũng vậy.
      const transient = ['STOP', 'MALFORMED_FUNCTION_CALL', 'UNEXPECTED_TOOL_CALL', 'OTHER'].includes(reason);
      throw new GeminiError(`Gemini không trả lời (lý do: ${reason})`, 502, { transient, empty: transient });
    }
    return text;
  }

  /** Kiểm tra mọi khóa và tên model khi khởi động, để báo lỗi cấu hình sớm. Chỉ cần một khóa dùng được. */
  async function check() {
    if (mock) return { ok: false, message: 'Chưa có GEMINI_API_KEY: chạy chế độ thử (trả lời mẫu)' };
    const results = await Promise.all(
      slots.map(async (slot) => {
        try {
          const { res } = await request(slot, BASE + '/models/' + model, {}, AbortSignal.timeout(10000));
          if (res.ok) return null;
          const data = await res.json().catch(() => ({}));
          return `Gemini lỗi (${res.status}): ${data?.error?.message || 'không rõ'}`;
        } catch (e) {
          return `Không kết nối được Gemini: ${e.message}`;
        }
      }),
    );
    const errors = results.filter(Boolean);
    if (errors.length === slots.length) return { ok: false, message: errors[0] };
    const count = slots.length > 1 ? `, ${slots.length - errors.length}/${slots.length} khóa dùng được` : '';
    return { ok: true, message: `Gemini sẵn sàng, model ${model}${count}` };
  }

  /** Trạng thái cho Web Admin: số khóa (không lộ giá trị khóa) và hạn mức RPM của từng model. */
  function status() {
    return {
      mock,
      model,
      fallback: fallback || null,
      keys: slots.length,
      keysRejected: slots.filter((slot) => slot.badUntil > now()).length,
      usingBackup: hadSpare && !spare,
      hasBackupKey: Boolean(spare),
      buckets: quota.snapshot(),
    };
  }

  return { generate, generateWithTools, generateContent, check, status, mock, model };
}

module.exports = { createGemini, GeminiError };

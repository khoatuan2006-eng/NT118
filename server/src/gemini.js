/**
 * Gọi Gemini qua REST API (dùng fetch có sẵn trong Node, không cần SDK).
 * Không có GEMINI_API_KEY thì chạy chế độ thử: trả lời mẫu để app vẫn test được.
 */

const { createQuota, retrySeconds } = require('./services/quota');
const { ApiError } = require('./errors');
const BASE = 'https://generativelanguage.googleapis.com/v1beta';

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
  constructor(internalMessage, status = 502, { retryAfter, cause } = {}) {
    const [code, message] = GEMINI_MESSAGES[status] || GEMINI_MESSAGES[502];
    super(
      status in GEMINI_MESSAGES ? status : 502,
      code,
      retryAfter ? `Đã chạm hạn mức Gemini. Thử lại sau ${retryAfter} giây.` : message,
    );
    this.internalMessage = internalMessage;
    if (cause) this.cause = cause;
    this.retryAfter = retryAfter;
    if (retryAfter) this.headers = { 'Retry-After': String(retryAfter) };
  }
}

function createGemini({
  apiKey = '',
  backupKey = '',
  model = 'gemini-3.5-flash-lite',
  fallback,
  limits = {},
  now = Date.now,
} = {}) {
  const mock = !apiKey;
  const models = [...new Set([model, fallback].filter(Boolean))];
  if (models.some((name) => !/^[a-z0-9.-]+$/.test(name))) throw Error('Tên model không hợp lệ');
  const quota = createQuota(models, limits, now);
  let activeKey = apiKey;

  async function request(url, options, signal) {
    const send = (key) =>
      fetch(url, {
        ...options,
        signal,
        redirect: 'error',
        headers: { 'Content-Type': 'application/json', 'x-goog-api-key': key },
      });
    const key = activeKey;
    let res = await send(key);
    if (backupKey && key !== backupKey && [400, 401, 403].includes(res.status)) {
      const failure = await res
        .clone()
        .json()
        .catch(() => null);
      const invalid = failure?.error?.details?.some((d) =>
        ['API_KEY_INVALID', 'API_KEY_EXPIRED'].includes(d.reason),
      );
      if (invalid || res.status === 401) {
        await res.body?.cancel();
        activeKey = backupKey;
        res = await send(backupKey);
      }
    }
    return res;
  }

  /**
   * @param {string} prompt câu hỏi/yêu cầu hiện tại
   * @param {{role: 'user'|'model', text: string}[]} history các lượt trước
   */
  async function generate(prompt, history = []) {
    if (mock) {
      return `**[Chế độ thử: máy chủ chưa có GEMINI_API_KEY]**\n\nMáy chủ đã nhận yêu cầu:\n\n> ${prompt.slice(0, 300).replace(/\n/g, '\n> ')}\n\nVí dụ công thức: $$E = mc^2$$`;
    }

    const contents = [
      ...history.map((h) => ({
        role: h.role === 'model' ? 'model' : 'user',
        parts: [{ text: String(h.text) }],
      })),
      { role: 'user', parts: [{ text: prompt }] },
    ];

    const body = JSON.stringify({
      systemInstruction: { parts: [{ text: SYSTEM_PROMPT }] },
      contents,
      generationConfig: { temperature: 0.4, maxOutputTokens: 3072 },
    });
    const total = AbortSignal.timeout(115000);
    let previous;
    let failed;
    for (let attempt = 0; attempt < models.length; attempt++) {
      const { bucket, wait } = quota.reserve(previous);
      if (!bucket) {
        if (failed && failed.status !== 429) throw failed;
        throw new GeminiError('Hết hạn mức tạm thời', 429, { retryAfter: wait });
      }
      previous = bucket.model;
      let res, data;
      try {
        const signal =
          attempt === 0 && models.length > 1 ? AbortSignal.any([total, AbortSignal.timeout(35000)]) : total;
        res = await request(
          BASE + '/models/' + bucket.model + ':generateContent',
          { method: 'POST', body },
          signal,
        );
        data = await res.json().catch((error) => {
          if (signal.aborted) throw error;
          return {};
        });
      } catch (error) {
        if (!['TimeoutError', 'AbortError'].includes(error.name))
          throw new GeminiError(`Lỗi kết nối Gemini: ${error.message}`, 502, { cause: error });
        failed = new GeminiError('Gemini phản hồi chậm', 504);
        quota.pause(bucket, 30);
        if (total.aborted) throw failed;
        continue;
      }
      if (res.ok) return readText(data);
      if (res.status === 429) {
        const violations = data?.error?.details?.flatMap((d) => d.violations || []) || [];
        const scoped =
          violations.length > 0 &&
          violations.every((v) => v.quotaDimensions?.model && /perminute/i.test(v.quotaId || ''));
        const seconds = retrySeconds(res, data);
        quota.pause(bucket, seconds, !scoped);
        failed = new GeminiError('Hết hạn mức Gemini', 429, { retryAfter: seconds });
        if (!scoped) throw failed;
      } else if ([502, 503, 504].includes(res.status)) {
        quota.pause(bucket, retrySeconds(res, data));
        failed = new GeminiError('Model tạm thời không khả dụng', res.status === 504 ? 504 : 502);
      } else {
        throw new GeminiError('Gemini từ chối yêu cầu');
      }
    }
    throw failed;
  }

  function readText(data) {
    const text = (data.candidates?.[0]?.content?.parts || [])
      .map((p) => p.text || '')
      .join('')
      .trim();
    if (!text) {
      const reason = data.promptFeedback?.blockReason || data.candidates?.[0]?.finishReason || 'không rõ';
      throw new GeminiError(`Gemini không trả lời (lý do: ${reason})`);
    }
    return text;
  }

  /** Kiểm tra API key và tên model khi khởi động, để báo lỗi cấu hình sớm. */
  async function check() {
    if (mock) return { ok: false, message: 'Chưa có GEMINI_API_KEY: chạy chế độ thử (trả lời mẫu)' };
    try {
      const res = await request(BASE + '/models/' + model, {}, AbortSignal.timeout(10000));
      if (res.ok) return { ok: true, message: `Gemini sẵn sàng, model ${model}` };
      const data = await res.json().catch(() => ({}));
      return { ok: false, message: `Gemini lỗi (${res.status}): ${data?.error?.message || 'không rõ'}` };
    } catch (e) {
      return { ok: false, message: `Không kết nối được Gemini: ${e.message}` };
    }
  }

  return { generate, check, mock, model };
}

module.exports = { createGemini, GeminiError };

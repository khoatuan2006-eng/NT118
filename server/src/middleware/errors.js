const { GeminiError } = require('../gemini');

class ApiError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

function handleError(err, req, res, next) {
  if (res.headersSent) return next(err);
  let problem = err;
  if (err instanceof GeminiError) {
    const messages = {
      429: ['GEMINI_QUOTA', 'Gemini đã hết hạn mức tạm thời. Hãy thử lại sau.'],
      504: ['GEMINI_TIMEOUT', 'Gemini phản hồi quá chậm. Hãy thử lại.'],
      502: ['GEMINI_ERROR', 'Gemini chưa trả lời được. Hãy thử lại sau.'],
    };
    problem = new ApiError(err.status, ...(messages[err.status] || messages[502]));
    if (err.status === 429 && err.retryAfter) {
      res.set('Retry-After', String(err.retryAfter));
      problem.message = 'Đã chạm hạn mức Gemini. Thử lại sau ' + err.retryAfter + ' giây.';
    }
  } else if (err.type === 'entity.parse.failed') {
    problem = new ApiError(400, 'INVALID_JSON', 'Body không phải JSON hợp lệ');
  } else if (err.type === 'entity.too.large') {
    problem = new ApiError(413, 'BODY_TOO_LARGE', 'Dữ liệu gửi lên quá lớn');
  } else if (err.status === 415) {
    problem = new ApiError(415, 'UNSUPPORTED_MEDIA', 'Hãy gửi JSON bằng UTF-8.');
  } else if (!(err instanceof ApiError)) {
    console.error('Lỗi máy chủ', req.id, err.name);
    problem = new ApiError(500, 'INTERNAL_ERROR', 'Lỗi máy chủ');
  }
  if (problem.status === 401) res.set('WWW-Authenticate', 'Bearer');
  res.status(problem.status).json({ error: problem.message, code: problem.code, requestId: req.id });
}

module.exports = { ApiError, handleError };

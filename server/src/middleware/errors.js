const { GeminiError } = require('../gemini');

const STATUS_TITLES = {
  400: 'Bad Request',
  401: 'Unauthorized',
  403: 'Forbidden',
  404: 'Not Found',
  409: 'Conflict',
  410: 'Gone',
  413: 'Payload Too Large',
  415: 'Unsupported Media Type',
  422: 'Unprocessable Entity',
  428: 'Precondition Required',
  429: 'Too Many Requests',
  500: 'Internal Server Error',
  502: 'Bad Gateway',
  503: 'Service Unavailable',
  504: 'Gateway Timeout',
};

class ApiError extends Error {
  constructor(status, code, message, extra = undefined) {
    super(message);
    this.status = status;
    this.code = code;
    this.extra = extra;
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

  const slug = String(problem.code || 'error')
    .toLowerCase()
    .replaceAll('_', '-');
  res.status(problem.status).json({
    type: `https://api.notecraft.app/problems/${slug}`,
    title: STATUS_TITLES[problem.status] || 'Error',
    status: problem.status,
    detail: problem.message,
    instance: req.originalUrl || req.url,
    code: problem.code,
    error: problem.message,
    requestId: req.id,
    ...(problem.extra || {}),
  });
}

module.exports = { ApiError, handleError };

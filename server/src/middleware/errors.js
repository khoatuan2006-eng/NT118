const { ApiError } = require('../errors');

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

function handleError(err, req, res, next) {
  if (res.headersSent) return next(err);
  let problem = err;

  if (err.type === 'entity.parse.failed') {
    problem = new ApiError(400, 'INVALID_JSON', 'Body không phải JSON hợp lệ');
  } else if (err.type === 'entity.too.large') {
    problem = new ApiError(413, 'BODY_TOO_LARGE', 'Dữ liệu gửi lên quá lớn');
  } else if (err.status === 415) {
    problem = new ApiError(415, 'UNSUPPORTED_MEDIA', 'Hãy gửi JSON bằng UTF-8.');
  } else if (!(err instanceof ApiError)) {
    console.error('Lỗi máy chủ', req.id, err.name);
    problem = new ApiError(500, 'INTERNAL_ERROR', 'Lỗi máy chủ');
  }

  if (problem.status >= 500 && err.internalMessage) {
    console.error('Upstream', req.id, problem.code, err.internalMessage);
  }
  if (problem.headers) res.set(problem.headers);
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

module.exports = { handleError };

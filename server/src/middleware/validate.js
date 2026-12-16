const { ApiError } = require('../errors');

function describe(issue) {
  const field = issue.path.join('.') || 'body';
  const hint = issue.code === 'too_big' ? ` vượt giới hạn ${issue.maximum}` : ' không hợp lệ';
  return `Trường "${field}"${hint}.`;
}

/** Dùng trong handler cho header, tham số rời... */
function parseOrThrow(schema, data) {
  const result = schema.safeParse(data);
  if (!result.success) throw new ApiError(400, 'VALIDATION_ERROR', describe(result.error.issues[0]));
  return result.data;
}

/** Dùng làm middleware: validate(schema), validate(schema, 'query'), validate(schema, 'params') */
function validate(schema, source = 'body') {
  return (req, _res, next) => {
    req.valid ??= {};
    req.valid[source] = parseOrThrow(schema, req[source] ?? {});
    next();
  };
}

/** Có body thì body phải là JSON. */
function requireJson(req, _res, next) {
  const hasBody = Number(req.get('content-length') || 0) > 0 || Boolean(req.get('transfer-encoding'));
  if (hasBody && !req.is('application/json')) {
    throw new ApiError(415, 'UNSUPPORTED_MEDIA', 'Hãy gửi application/json.');
  }
  next();
}

module.exports = { validate, parseOrThrow, requireJson };

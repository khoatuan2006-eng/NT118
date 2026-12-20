const { ApiError } = require('../errors');

/**
 * Phân trang keyset dùng chung cho Phòng nhóm và Web Admin (cùng cách làm với /notes):
 * cursor là base64url của { s: tên kiểu sắp xếp, k: khóa của dòng cuối trang trước }.
 */
const encodeCursor = (sort, key) => Buffer.from(JSON.stringify({ s: sort, k: key })).toString('base64url');

function decodeCursor(cursor, sort, size) {
  if (!cursor) return null;
  try {
    const value = JSON.parse(Buffer.from(cursor, 'base64url').toString('utf8'));
    if (value.s === sort && Array.isArray(value.k) && value.k.length === size) return value.k;
  } catch {
    /* rơi xuống lỗi bên dưới */
  }
  throw new ApiError(400, 'INVALID_CURSOR', 'Cursor không hợp lệ.');
}

/** rows lấy dư 1 dòng (LIMIT limit + 1) để biết còn trang sau hay không. */
function page(rows, limit, sort, keyOf, map = (r) => r) {
  const items = rows.slice(0, limit);
  const hasMore = rows.length > limit;
  return {
    items: items.map(map),
    hasMore,
    nextCursor: hasMore ? encodeCursor(sort, keyOf(items[items.length - 1])) : null,
  };
}

/** Thoát % và _ để dùng chuỗi người dùng nhập trong LIKE. */
const likePattern = (q) => q.replace(/[\\%_]/g, '\\$&');

const ms = (date) => (date ? new Date(date).getTime() : null);

module.exports = { encodeCursor, decodeCursor, page, likePattern, ms };

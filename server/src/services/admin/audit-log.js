const { decodeCursor, page, ms } = require('../paging');
const { person } = require('./common');

// ======================= Nhật ký quản trị =======================

async function listAudit(db, { cursor, limit }) {
  const args = [];
  let after = '';
  const key = decodeCursor(cursor, 'audit', 2);
  if (key)
    after = `WHERE (a.created_at, a.id) < ($${args.push(key[0])}::timestamptz, $${args.push(key[1])}::bigint)`;
  const res = await db.query(
    `SELECT a.*, a.created_at::text AS k0, u.email AS admin_email, u.display_name AS admin_name
       FROM admin_audit_logs a LEFT JOIN users u ON u.uid = a.admin_uid
      ${after} ORDER BY a.created_at DESC, a.id DESC LIMIT $${args.push(limit + 1)}`,
    args,
  );
  return page(
    res.rows,
    limit,
    'audit',
    (r) => [r.k0, String(r.id)],
    (r) => ({
      id: String(r.id),
      admin: person(r.admin_uid, r.admin_email, r.admin_name),
      action: r.action,
      targetType: r.target_type,
      targetId: r.target_id,
      detail: r.detail,
      createdAt: ms(r.created_at),
    }),
  );
}

module.exports = {
  listAudit,
};

const PHOTO_PATTERN = '([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg)';
const PHOTO_NAME = /[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\.jpg/g;
const num = (value) => Number(value ?? 0);
const clip = (text, max) => (text && text.length > max ? `${text.slice(0, max)}…` : text);
const person = (uid, email, displayName) => (uid ? { uid, email, displayName } : null);

async function audit(db, adminUid, action, targetType, targetId, detail = {}) {
  await db.query(
    `INSERT INTO admin_audit_logs (admin_uid, action, target_type, target_id, detail)
     VALUES ($1, $2, $3, $4, $5::jsonb)`,
    [adminUid, action, targetType, targetId === null ? null : String(targetId), JSON.stringify(detail)],
  );
}

module.exports = {
  PHOTO_PATTERN,
  PHOTO_NAME,
  num,
  clip,
  person,
  audit,
};

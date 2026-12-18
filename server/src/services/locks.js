/**
 * Khóa trong transaction để server_seq luôn tăng đúng thứ tự commit với từng người đọc.
 *
 * Máy chỉ nhớ một con số (cursor) nên khi nó đọc "mọi dòng có server_seq > cursor", không được còn
 * transaction nào đang giữ một server_seq nhỏ hơn mà chưa commit. Trước khi có chia sẻ, mỗi người
 * chỉ đọc dữ liệu của chính mình nên khóa theo tài khoản là đủ.
 *
 * Với chia sẻ, một ghi chú được nhiều người đọc và sửa. Quy tắc:
 * - Tài khoản chưa dính tới chia sẻ: khóa chung (shared) SHARING + khóa riêng của tài khoản,
 *   nên các tài khoản như vậy vẫn chạy song song với nhau.
 * - Tài khoản có chia sẻ (là chủ hoặc người nhận, kể cả đã thu hồi) và mọi thao tác chia sẻ:
 *   khóa độc quyền SHARING, chạy tuần tự với mọi giao dịch khác.
 * Mỗi giao dịch lấy khóa SHARING trước rồi mới tới khóa tài khoản, nên không thể khóa chéo nhau.
 */
const SHARING = 'notecraft:sharing';

const exclusive = (client) => client.query('SELECT pg_advisory_xact_lock(hashtext($1))', [SHARING]);

async function lockAccount(client, uid) {
  const shared = await client.query(
    'SELECT 1 FROM note_shares WHERE owner_uid = $1 OR user_uid = $1 LIMIT 1',
    [uid],
  );
  if (shared.rowCount) return exclusive(client);
  await client.query('SELECT pg_advisory_xact_lock_shared(hashtext($1))', [SHARING]);
  await client.query('SELECT pg_advisory_xact_lock(hashtext($1))', [uid]);
}

module.exports = { lockAccount, lockSharing: exclusive };

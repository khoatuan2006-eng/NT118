import { Link } from 'react-router';
import { usePaged } from '../hooks';
import { AUDIT_LABELS, fmtDateTime, personLabel } from '../format';
import { Empty, ErrorBox, LoadMore, PageHeader } from '../ui';
import type { AuditEntry } from '../types';

function TargetLink({ entry }: { entry: AuditEntry }) {
  const id = entry.targetId;
  if (!id) return <span className="muted">—</span>;
  // uid có thể dài (vd. admin-<uuid>): rút gọn để không ép cột chi tiết, uid đầy đủ ở tooltip.
  if (entry.targetType === 'user')
    return (
      <Link to={`/users/${encodeURIComponent(id)}`} title={id}>
        {id.length > 24 ? `${id.slice(0, 22)}…` : id}
      </Link>
    );
  if (entry.targetType === 'space') return <Link to={`/spaces/${id}`}>{id.slice(0, 8)}…</Link>;
  return <code className="small">{id.slice(0, 8)}…</code>;
}

/** Chi tiết dạng "khóa: giá trị" ngắn gọn; hiển thị bằng chữ thuần. */
const describe = (detail: Record<string, unknown>) =>
  Object.entries(detail)
    .map(([k, v]) => `${k}: ${typeof v === 'object' ? JSON.stringify(v) : String(v)}`)
    .join(' · ');

export function AuditPage() {
  const list = usePaged<AuditEntry>('/api/v1/admin/audit-logs', { limit: 50 });
  return (
    <>
      <PageHeader title="Nhật ký quản trị" subtitle="Mọi thao tác thay đổi dữ liệu của Admin (kể cả qua dòng lệnh)." />
      <ErrorBox error={list.error} onRetry={list.reload} />
      <section className="card">
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Thời điểm</th>
                <th>Người thực hiện</th>
                <th>Thao tác</th>
                <th>Đối tượng</th>
                <th>Chi tiết</th>
              </tr>
            </thead>
            <tbody>
              {list.items.map((e) => (
                <tr key={e.id}>
                  <td className="nowrap">{fmtDateTime(e.createdAt)}</td>
                  <td>{e.admin ? personLabel(e.admin) : <span className="muted">Dòng lệnh / đã xóa</span>}</td>
                  <td>{AUDIT_LABELS[e.action] ?? e.action}</td>
                  <td>
                    <TargetLink entry={e} />
                  </td>
                  <td className="muted small detail">{describe(e.detail)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {!list.loading && !list.items.length && <Empty>Chưa có thao tác nào.</Empty>}
        <LoadMore hasMore={list.hasMore} loading={list.loading} onClick={list.loadMore} />
      </section>
    </>
  );
}

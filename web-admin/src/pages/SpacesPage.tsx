import { useState } from 'react';
import { Link } from 'react-router';
import { useDebounced, usePaged } from '../hooks';
import { fmtDate, fmtInt, fmtRelative, personLabel } from '../format';
import { Badge, Empty, ErrorBox, LoadMore, PageHeader, StatusTag } from '../ui';
import type { SpaceRow } from '../types';

export function SpaceStatus({ space }: { space: Pick<SpaceRow, 'isLocked' | 'isArchived'> }) {
  if (space.isLocked) return <StatusTag tone="critical">Bị khóa</StatusTag>;
  if (space.isArchived) return <StatusTag tone="neutral">Đã lưu trữ</StatusTag>;
  return <StatusTag tone="good">Hoạt động</StatusTag>;
}

export function SpacesPage() {
  const [q, setQ] = useState('');
  const [locked, setLocked] = useState('');
  const [archived, setArchived] = useState('');
  const query = useDebounced(q.trim());
  const list = usePaged<SpaceRow>('/api/v1/admin/spaces', { q: query, locked, archived, limit: 30 });

  return (
    <>
      <PageHeader title="Phòng nhóm" subtitle="Phòng học / phòng họp: thành viên, mức hoạt động, khóa phòng vi phạm." />
      <div className="filters">
        <input
          type="search"
          className="search"
          placeholder="Tìm theo tên phòng, mô tả, email chủ phòng hoặc mã vào phòng…"
          value={q}
          onChange={(e) => setQ(e.target.value)}
          aria-label="Tìm phòng"
        />
        <select value={locked} onChange={(e) => setLocked(e.target.value)} aria-label="Khóa">
          <option value="">Khóa: tất cả</option>
          <option value="true">Đang bị khóa</option>
          <option value="false">Không bị khóa</option>
        </select>
        <select value={archived} onChange={(e) => setArchived(e.target.value)} aria-label="Lưu trữ">
          <option value="">Lưu trữ: tất cả</option>
          <option value="false">Đang mở</option>
          <option value="true">Đã lưu trữ</option>
        </select>
      </div>
      <ErrorBox error={list.error} onRetry={list.reload} />
      <section className={`card ${list.loading && list.items.length ? 'is-busy' : ''}`}>
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Phòng</th>
                <th>Chủ phòng</th>
                <th>Trạng thái</th>
                <th className="num">Thành viên</th>
                <th className="num">Buổi</th>
                <th className="num">Thẻ</th>
                <th className="num">Báo cáo chờ</th>
                <th>Hoạt động gần nhất</th>
                <th>Tạo</th>
              </tr>
            </thead>
            <tbody>
              {list.items.map((s) => (
                <tr key={s.id}>
                  <td>
                    <Link to={`/spaces/${s.id}`} className="strong-link">
                      {s.name}
                    </Link>
                    <div className="muted small">
                      Mã <code>{s.joinCode}</code>
                    </div>
                  </td>
                  <td>
                    {s.owner ? <Link to={`/users/${encodeURIComponent(s.owner.uid)}`}>{personLabel(s.owner)}</Link> : '—'}
                  </td>
                  <td>
                    <SpaceStatus space={s} />
                  </td>
                  <td className="num">{fmtInt(s.memberCount)}</td>
                  <td className="num">{fmtInt(s.sessionCount)}</td>
                  <td className="num">{fmtInt(s.postCount)}</td>
                  <td className="num">
                    {s.pendingReports ? (
                      <Link to={`/reports?spaceId=${s.id}`}>
                        <Badge kind="outline">{fmtInt(s.pendingReports)}</Badge>
                      </Link>
                    ) : (
                      0
                    )}
                  </td>
                  <td>{fmtRelative(s.lastActivityAt)}</td>
                  <td>{fmtDate(s.createdAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {!list.loading && !list.items.length && <Empty>Không có phòng nào khớp bộ lọc.</Empty>}
        <LoadMore hasMore={list.hasMore} loading={list.loading} onClick={list.loadMore} />
      </section>
    </>
  );
}

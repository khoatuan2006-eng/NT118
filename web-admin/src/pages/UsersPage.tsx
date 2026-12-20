import { useState } from 'react';
import { Link } from 'react-router';
import { useDebounced, usePaged } from '../hooks';
import { fmtBytes, fmtDate, fmtInt, fmtRelative } from '../format';
import { Avatar, Badge, Empty, ErrorBox, LoadMore, PageHeader, StatusTag } from '../ui';
import type { UserListItem } from '../types';

export function UsersPage() {
  const [q, setQ] = useState('');
  const [role, setRole] = useState('');
  const [locked, setLocked] = useState('');
  const query = useDebounced(q.trim());
  const list = usePaged<UserListItem>('/api/v1/admin/users', { q: query, role, locked, limit: 30 });

  return (
    <>
      <PageHeader title="Người dùng" subtitle="Tìm tài khoản, xem mức dùng tài nguyên, đổi quyền, khóa tài khoản." />
      <div className="filters">
        <input
          type="search"
          className="search"
          placeholder="Tìm theo email, tên hoặc UID…"
          value={q}
          onChange={(e) => setQ(e.target.value)}
          aria-label="Tìm tài khoản"
        />
        <select value={role} onChange={(e) => setRole(e.target.value)} aria-label="Quyền">
          <option value="">Mọi quyền</option>
          <option value="admin">Quản trị viên</option>
          <option value="user">Người dùng</option>
        </select>
        <select value={locked} onChange={(e) => setLocked(e.target.value)} aria-label="Trạng thái">
          <option value="">Mọi trạng thái</option>
          <option value="false">Đang hoạt động</option>
          <option value="true">Đang bị khóa</option>
        </select>
      </div>
      <ErrorBox error={list.error} onRetry={list.reload} />
      <section className={`card ${list.loading && list.items.length ? 'is-busy' : ''}`}>
        <div className="table-wrap">
          <table className="table">
            <thead>
              <tr>
                <th>Tài khoản</th>
                <th>Quyền / trạng thái</th>
                <th className="num">Ghi chú</th>
                <th className="num">Phòng</th>
                <th className="num">Ảnh</th>
                <th className="num">AI 30 ngày</th>
                <th className="num">Thiết bị</th>
                <th>Tạo lúc</th>
                <th>Đăng nhập gần nhất</th>
              </tr>
            </thead>
            <tbody>
              {list.items.map((u) => {
                const name = u.displayName || u.email || u.uid;
                return (
                  <tr key={u.uid}>
                    <td>
                      <Link to={`/users/${encodeURIComponent(u.uid)}`} className="person">
                        <Avatar name={name} url={u.photoUrl} />
                        <span>
                          <span className="person-name">{u.displayName || 'Không tên'}</span>
                          <span className="muted small">{u.email}</span>
                        </span>
                      </Link>
                    </td>
                    <td>
                      <div className="tags">
                        {u.role === 'admin' && <Badge kind="accent">Admin</Badge>}
                        {u.isLocked ? (
                          <StatusTag tone="critical">Đang khóa</StatusTag>
                        ) : (
                          <StatusTag tone="good">Hoạt động</StatusTag>
                        )}
                      </div>
                    </td>
                    <td className="num">{fmtInt(u.usage.notes)}</td>
                    <td className="num">{fmtInt(u.usage.spaces)}</td>
                    <td className="num">{fmtBytes(u.usage.photoBytes)}</td>
                    <td className="num">{fmtInt(u.usage.aiCalls30d)}</td>
                    <td className="num">{fmtInt(u.usage.activeDevices)}</td>
                    <td>{fmtDate(u.createdAt)}</td>
                    <td>{fmtRelative(u.lastLoginAt)}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
        {!list.loading && !list.items.length && <Empty>Không có tài khoản nào khớp bộ lọc.</Empty>}
        <LoadMore hasMore={list.hasMore} loading={list.loading} onClick={list.loadMore} />
      </section>
    </>
  );
}

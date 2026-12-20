import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { api } from '../api';
import { useAdmin } from '../auth';
import { useApi } from '../hooks';
import { AI_ACTION_LABELS, fmtBytes, fmtDate, fmtDateTime, fmtInt, fmtRelative } from '../format';
import { BarList } from '../charts';
import {
  Avatar,
  Badge,
  Button,
  Card,
  Empty,
  ErrorBox,
  Field,
  Loading,
  Modal,
  PageHeader,
  StatTile,
  StatusTag,
  useAction,
  useConfirm,
  useToast,
} from '../ui';
import type { UserDetail } from '../types';

export function UserDetailPage() {
  const { uid = '' } = useParams();
  const me = useAdmin();
  const path = `/api/v1/admin/users/${encodeURIComponent(uid)}`;
  const { data: user, error, loading, reload, setData } = useApi<UserDetail>(path);
  const { busy, run } = useAction();
  const toast = useToast();
  const [confirm, confirmDialog] = useConfirm();
  const [lockOpen, setLockOpen] = useState(false);
  const [reason, setReason] = useState('');
  const isSelf = uid === me.uid;

  if (!user) return error ? <ErrorBox error={error} onRetry={reload} /> : <Loading />;
  const name = user.displayName || user.email || user.uid;

  const patch = (body: Record<string, unknown>, message: string) =>
    run(
      'patch',
      async () => {
        setData(await api<UserDetail>(path, { method: 'PATCH', body }));
        return true;
      },
      message,
    );

  async function toggleRole() {
    const toAdmin = user!.role !== 'admin';
    const ok = await confirm({
      title: toAdmin ? 'Cấp quyền quản trị' : 'Thu quyền quản trị',
      message: toAdmin ? (
        <p>
          <strong>{name}</strong> sẽ vào được Web Admin: xem thống kê, khóa tài khoản, kiểm duyệt nội dung.
        </p>
      ) : (
        <p>
          <strong>{name}</strong> mất quyền vào Web Admin ngay lập tức. Lưu ý: email có trong <code>ADMIN_EMAILS</code>{' '}
          sẽ được cấp lại quyền ở lần đăng nhập sau.
        </p>
      ),
      confirmLabel: toAdmin ? 'Cấp quyền Admin' : 'Thu quyền',
      danger: !toAdmin,
    });
    if (ok) await patch({ role: toAdmin ? 'admin' : 'user' }, toAdmin ? 'Đã cấp quyền Admin.' : 'Đã thu quyền Admin.');
  }

  async function lock() {
    const done = await patch(
      { locked: true, lockedReason: reason.trim() || null },
      'Đã khóa tài khoản và thu hồi mọi phiên đăng nhập.',
    );
    if (done) {
      setLockOpen(false);
      setReason('');
    }
  }

  async function unlock() {
    const ok = await confirm({
      title: 'Mở khóa tài khoản',
      message: <p>{name} sẽ đăng nhập và đồng bộ lại được.</p>,
      confirmLabel: 'Mở khóa',
    });
    if (ok) await patch({ locked: false }, 'Đã mở khóa tài khoản.');
  }

  async function revokeSessions() {
    const ok = await confirm({
      title: 'Đăng xuất mọi thiết bị',
      message: (
        <p>
          Thu hồi {fmtInt(user!.sessions.length)} phiên đăng nhập của {name}. Mỗi thiết bị phải đăng nhập lại (dữ liệu
          chưa đồng bộ trên máy vẫn được giữ).
        </p>
      ),
      confirmLabel: 'Thu hồi',
      danger: true,
    });
    if (!ok) return;
    const result = await run('revoke', () =>
      api<{ revoked: number }>(`${path}/sessions`, { method: 'DELETE' }),
    );
    if (result) {
      reload();
      toast(`Đã thu hồi ${fmtInt(result.revoked)} phiên.`);
    }
  }

  const u = user.usage;
  return (
    <>
      <p className="crumbs">
        <Link to="/users">← Người dùng</Link>
      </p>
      <PageHeader
        title={user.displayName || 'Không tên'}
        subtitle={
          <span className="person-head">
            <Avatar name={name} url={user.photoUrl} size={20} />
            {user.email} · <code>{user.uid}</code>
          </span>
        }
        actions={
          <>
            <Button onClick={toggleRole} disabled={isSelf} busy={busy === 'patch'} title={isSelf ? 'Không tự đổi quyền của mình' : undefined}>
              {user.role === 'admin' ? 'Thu quyền Admin' : 'Cấp quyền Admin'}
            </Button>
            <Button onClick={revokeSessions} disabled={!user.sessions.length} busy={busy === 'revoke'}>
              Đăng xuất mọi thiết bị
            </Button>
            {user.isLocked ? (
              <Button variant="primary" onClick={unlock} busy={busy === 'patch'}>
                Mở khóa
              </Button>
            ) : (
              <Button variant="danger" onClick={() => setLockOpen(true)} disabled={isSelf}>
                Khóa tài khoản
              </Button>
            )}
          </>
        }
      />
      <ErrorBox error={error} onRetry={reload} />

      <div className={loading ? 'is-busy' : ''}>
        <div className="tags spaced">
          {user.role === 'admin' ? <Badge kind="accent">Quản trị viên</Badge> : <Badge>Người dùng</Badge>}
          {user.isLocked ? (
            <StatusTag tone="critical">
              Đang khóa từ {fmtDateTime(user.lockedAt)}
              {user.lockedReason ? ` · ${user.lockedReason}` : ''}
            </StatusTag>
          ) : (
            <StatusTag tone="good">Đang hoạt động</StatusTag>
          )}
          <span className="muted small">
            Tạo {fmtDate(user.createdAt)} · đăng nhập gần nhất {fmtRelative(user.lastLoginAt)}
          </span>
        </div>

        <p className="privacy-note">
          Vì quyền riêng tư, Web Admin chỉ hiện số liệu, không hiện tiêu đề hay nội dung ghi chú cá nhân.
        </p>

        <div className="kpis">
          <StatTile label="Ghi chú" value={u.activeNotes} note={`${fmtInt(u.trashedNotes)} trong thùng rác · ${fmtInt(u.folders)} thư mục`} />
          <StatTile label="Chia sẻ" value={u.sharesGiven} note={`nhận ${fmtInt(u.sharesReceived)} ghi chú`} />
          <StatTile label="Phòng nhóm" value={u.spacesJoined} note={`chủ ${fmtInt(u.spacesOwned)} phòng`} />
          <StatTile label="Thẻ & bình luận" value={u.posts + u.comments} note={`${fmtInt(u.posts)} thẻ · ${fmtInt(u.comments)} bình luận`} />
          <StatTile label="Ảnh" display={fmtBytes(u.photoBytes)} note={`${fmtInt(u.photos)} ảnh`} />
          <StatTile label="Lượt gọi AI (30 ngày)" value={u.aiCalls30d} note={`tổng ${fmtInt(u.aiCallsTotal)} · gần nhất ${fmtRelative(u.lastAiAt)}`} />
          <StatTile label="Báo cáo đã gửi" value={u.reportsFiled} />
        </div>

        <div className="grid-2">
          <Card title="Thiết bị đang đăng nhập" subtitle="Mỗi lần làm mới phiên tạo một mốc mới">
            {user.sessions.length ? (
              <div className="table-wrap">
                <table className="table compact">
                  <thead>
                    <tr>
                      <th>Thiết bị</th>
                      <th>Hoạt động gần nhất</th>
                      <th>Hết hạn</th>
                    </tr>
                  </thead>
                  <tbody>
                    {user.sessions.map((s) => (
                      <tr key={s.id}>
                        <td>{s.deviceName || 'Không rõ'}</td>
                        <td>{fmtRelative(s.lastActiveAt)}</td>
                        <td>{fmtDate(s.expiresAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <Empty>Không có phiên nào còn hiệu lực.</Empty>
            )}
          </Card>
          <Card title="AI theo tính năng (30 ngày)">
            <BarList
              rows={user.aiByAction30d.map((a) => ({
                key: a.action,
                label: AI_ACTION_LABELS[a.action] ?? a.action,
                value: a.calls,
                hint: `${fmtInt(a.errors)} lỗi`,
              }))}
              empty="Chưa dùng AI trong 30 ngày."
            />
          </Card>
        </div>
      </div>

      <Modal
        open={lockOpen}
        title={`Khóa tài khoản ${name}`}
        onClose={() => setLockOpen(false)}
        footer={
          <>
            <Button onClick={() => setLockOpen(false)}>Hủy</Button>
            <Button variant="danger" onClick={lock} busy={busy === 'patch'}>
              Khóa và đăng xuất mọi thiết bị
            </Button>
          </>
        }
      >
        <p>
          Tài khoản bị khóa không đăng nhập, đồng bộ hay gọi AI được nữa; mọi phiên bị thu hồi ngay. Dữ liệu vẫn được
          giữ nguyên và mở khóa lại được.
        </p>
        <Field label="Lý do (người dùng sẽ thấy khi liên hệ hỗ trợ)">
          <textarea rows={3} maxLength={1000} value={reason} onChange={(e) => setReason(e.target.value)} />
        </Field>
      </Modal>
      {confirmDialog}
    </>
  );
}

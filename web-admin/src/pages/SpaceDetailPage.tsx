import { useState } from 'react';
import { Link, useParams } from 'react-router';
import { api } from '../api';
import { useApi } from '../hooks';
import { fmtDate, fmtDateTime, fmtInt, fmtRelative, personLabel } from '../format';
import {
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
} from '../ui';
import { SpaceStatus } from './SpacesPage';
import type { SpaceDetail } from '../types';

export function SpaceDetailPage() {
  const { spaceId = '' } = useParams();
  const path = `/api/v1/admin/spaces/${spaceId}`;
  const { data: space, error, loading, reload, setData } = useApi<SpaceDetail>(path);
  const { busy, run } = useAction();
  const [confirm, confirmDialog] = useConfirm();
  const [lockOpen, setLockOpen] = useState(false);
  const [reason, setReason] = useState('');

  if (!space) return error ? <ErrorBox error={error} onRetry={reload} /> : <Loading />;

  const patch = (body: Record<string, unknown>, message: string) =>
    run(
      'patch',
      async () => {
        setData(await api<SpaceDetail>(path, { method: 'PATCH', body }));
        return true;
      },
      message,
    );

  async function lock() {
    if (await patch({ locked: true, lockedReason: reason.trim() || null }, 'Đã khóa phòng.')) {
      setLockOpen(false);
      setReason('');
    }
  }

  async function unlock() {
    const ok = await confirm({
      title: 'Mở khóa phòng',
      message: <p>Thành viên lại thả thẻ, bình luận và Fork được trong “{space!.name}”.</p>,
      confirmLabel: 'Mở khóa',
    });
    if (ok) await patch({ locked: false }, 'Đã mở khóa phòng.');
  }

  async function toggleArchive() {
    const archive = !space!.isArchived;
    const ok = await confirm({
      title: archive ? 'Lưu trữ phòng' : 'Bỏ lưu trữ phòng',
      message: archive ? (
        <p>Phòng chỉ còn xem được, không ai vào thêm hay thả thẻ mới. Chủ phòng cũng có thể tự lưu trữ.</p>
      ) : (
        <p>Phòng mở lại bình thường cho mọi thành viên.</p>
      ),
      confirmLabel: archive ? 'Lưu trữ' : 'Bỏ lưu trữ',
    });
    if (ok) await patch({ archived: archive }, archive ? 'Đã lưu trữ phòng.' : 'Đã mở lại phòng.');
  }

  const pending = space.reports.pending ?? 0;
  return (
    <>
      <p className="crumbs">
        <Link to="/spaces">← Phòng nhóm</Link>
      </p>
      <PageHeader
        title={space.name}
        subtitle={
          <>
            Mã vào phòng <code>{space.joinCode}</code> · chủ phòng{' '}
            {space.owner ? (
              <Link to={`/users/${encodeURIComponent(space.owner.uid)}`}>{personLabel(space.owner)}</Link>
            ) : (
              '—'
            )}{' '}
            · tạo {fmtDate(space.createdAt)}
          </>
        }
        actions={
          <>
            <Button onClick={toggleArchive} busy={busy === 'patch'}>
              {space.isArchived ? 'Bỏ lưu trữ' : 'Lưu trữ'}
            </Button>
            {space.isLocked ? (
              <Button variant="primary" onClick={unlock} busy={busy === 'patch'}>
                Mở khóa phòng
              </Button>
            ) : (
              <Button variant="danger" onClick={() => setLockOpen(true)}>
                Khóa phòng
              </Button>
            )}
          </>
        }
      />
      <ErrorBox error={error} onRetry={reload} />
      <div className={loading ? 'is-busy' : ''}>
        <div className="tags spaced">
          <SpaceStatus space={space} />
          {space.isLocked && space.lockedReason && <span className="muted">Lý do: {space.lockedReason}</span>}
        </div>
        {space.description && <p className="description">{space.description}</p>}

        <div className="kpis">
          <StatTile label="Thành viên" value={space.memberCount} />
          <StatTile label="Buổi học / họp" value={space.sessionCount} />
          <StatTile label="Thẻ ghi chú" value={space.postCount} />
          <StatTile
            label="Báo cáo chờ duyệt"
            value={pending}
            status={pending ? { tone: 'warning', text: 'Cần xử lý' } : undefined}
            note={
              <Link to={`/reports?spaceId=${space.id}${pending ? '' : '&status=resolved'}`}>Xem báo cáo của phòng →</Link>
            }
          />
          <StatTile label="Hoạt động gần nhất" display={fmtRelative(space.lastActivityAt)} />
        </div>

        <div className="grid-2">
          <Card title="Thành viên" subtitle={`${fmtInt(space.members.length)} người`}>
            <div className="table-wrap">
              <table className="table compact">
                <thead>
                  <tr>
                    <th>Tài khoản</th>
                    <th>Vai trò</th>
                    <th>Tham gia</th>
                  </tr>
                </thead>
                <tbody>
                  {space.members.map((m) => (
                    <tr key={m.uid}>
                      <td>
                        <Link to={`/users/${encodeURIComponent(m.uid)}`}>{personLabel(m)}</Link>
                        {m.isLocked && (
                          <>
                            {' '}
                            <StatusTag tone="critical">Bị khóa</StatusTag>
                          </>
                        )}
                      </td>
                      <td>{m.role === 'host' ? <Badge kind="accent">Host</Badge> : <Badge>Thành viên</Badge>}</td>
                      <td>{fmtDate(m.joinedAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </Card>
          <Card title="Buổi học / họp" subtitle="Nội dung thẻ chỉ xem được qua báo cáo vi phạm">
            {space.sessions.length ? (
              <div className="table-wrap">
                <table className="table compact">
                  <thead>
                    <tr>
                      <th>Tiêu đề</th>
                      <th className="num">Thẻ</th>
                      <th className="num">Đã gỡ</th>
                      <th>Bản tổng hợp sửa lúc</th>
                    </tr>
                  </thead>
                  <tbody>
                    {space.sessions.map((s) => (
                      <tr key={s.id}>
                        <td>{s.title}</td>
                        <td className="num">{fmtInt(s.posts)}</td>
                        <td className="num">{fmtInt(s.removedPosts)}</td>
                        <td>{fmtDateTime(s.masterUpdatedAt)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <Empty>Phòng chưa có buổi nào.</Empty>
            )}
          </Card>
        </div>
      </div>

      <Modal
        open={lockOpen}
        title={`Khóa phòng “${space.name}”`}
        onClose={() => setLockOpen(false)}
        footer={
          <>
            <Button onClick={() => setLockOpen(false)}>Hủy</Button>
            <Button variant="danger" onClick={lock} busy={busy === 'patch'}>
              Khóa phòng
            </Button>
          </>
        }
      >
        <p>
          Phòng bị khóa chỉ còn xem được: không vào thêm, không thả thẻ, bình luận, 👍 hay Fork. Thành viên thấy lý do
          khóa bên dưới.
        </p>
        <Field label="Lý do khóa">
          <textarea rows={3} maxLength={1000} value={reason} onChange={(e) => setReason(e.target.value)} />
        </Field>
      </Modal>
      {confirmDialog}
    </>
  );
}

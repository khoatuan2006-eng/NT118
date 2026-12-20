import { useState } from 'react';
import { Link } from 'react-router';
import { api } from '../api';
import { useApi } from '../hooks';
import { fmtBytes, fmtDate, fmtInt, personLabel } from '../format';
import { BarList } from '../charts';
import {
  Button,
  Card,
  ErrorBox,
  Field,
  Loading,
  PageHeader,
  StatTile,
  StatusTag,
  useAction,
  useConfirm,
  useToast,
} from '../ui';
import type { CleanupResult, StorageSummary } from '../types';

export function StoragePage() {
  const { data, error, loading, reload } = useApi<StorageSummary>('/api/v1/admin/storage/summary');
  const { busy, run } = useAction();
  const toast = useToast();
  const [confirm, confirmDialog] = useConfirm();
  const [olderThanDays, setOlderThanDays] = useState(7);
  const [preview, setPreview] = useState<CleanupResult | null>(null);

  async function checkOrphans() {
    const result = await run('dry', () =>
      api<CleanupResult>('/api/v1/admin/storage/cleanup-orphan-photos', {
        body: { dryRun: true, olderThanDays },
      }),
    );
    if (result) setPreview(result);
  }

  async function deleteOrphans() {
    if (!preview) return;
    const ok = await confirm({
      title: 'Xóa ảnh mồ côi',
      message: (
        <p>
          Xóa vĩnh viễn khoảng {fmtInt(preview.photos)} ảnh ({fmtBytes(preview.bytes)}) không còn ghi chú, thẻ hay Bản
          tổng hợp nào nhắc tới và đã tải lên quá {fmtInt(olderThanDays)} ngày. Không hoàn tác được.
        </p>
      ),
      confirmLabel: 'Xóa vĩnh viễn',
      danger: true,
    });
    if (!ok) return;
    const result = await run('delete', () =>
      api<CleanupResult>('/api/v1/admin/storage/cleanup-orphan-photos', {
        body: { dryRun: false, olderThanDays },
      }),
    );
    if (result) {
      setPreview(null);
      reload();
      toast(`Đã xóa ${fmtInt(result.photos)} ảnh, giải phóng ${fmtBytes(result.bytes)}.`);
    }
  }

  async function purgeTrash() {
    const ok = await confirm({
      title: 'Dọn thùng rác quá hạn',
      message: (
        <p>
          Xóa vĩnh viễn {fmtInt(data?.notes.expiredTrash ?? 0)} ghi chú nằm trong thùng rác quá{' '}
          {fmtInt(data?.notes.trashDays ?? 30)} ngày (máy chủ vẫn tự dọn mỗi 6 giờ). Các máy sẽ nhận lệnh xóa ở lần
          đồng bộ sau.
        </p>
      ),
      confirmLabel: 'Dọn ngay',
      danger: true,
    });
    if (!ok) return;
    const result = await run('purge', () =>
      api<{ purged: number }>('/api/v1/admin/storage/purge-expired-trash', { body: {} }),
    );
    if (result) {
      reload();
      toast(`Đã xóa vĩnh viễn ${fmtInt(result.purged)} ghi chú.`);
    }
  }

  if (!data) return error ? <ErrorBox error={error} onRetry={reload} /> : <Loading />;
  const photoShare = data.databaseBytes ? Math.min(1, data.photos.bytes / data.databaseBytes) : 0;

  return (
    <>
      <PageHeader title="Dung lượng & dọn dẹp" subtitle="Ảnh lưu trực tiếp trong PostgreSQL (BYTEA) nên chiếm phần lớn dung lượng." />
      <ErrorBox error={error} onRetry={reload} />
      <div className={loading ? 'is-busy' : ''}>
        <div className="kpis">
          <StatTile label="Cơ sở dữ liệu" display={fmtBytes(data.databaseBytes)} />
          <StatTile
            label="Ảnh"
            display={fmtBytes(data.photos.bytes)}
            note={`${fmtInt(data.photos.count)} ảnh · ${Math.round(photoShare * 100)}% dung lượng DB`}
          />
          <StatTile
            label="Ảnh trung bình"
            display={fmtBytes(data.photos.avgBytes)}
            note={`lớn nhất ${fmtBytes(data.photos.maxBytes)}`}
          />
          <StatTile label="Ghi chú đang dùng" value={data.notes.active} />
          <StatTile
            label="Trong thùng rác"
            value={data.notes.trashed}
            note={`${fmtInt(data.notes.expiredTrash)} quá ${data.notes.trashDays} ngày`}
          />
          <StatTile label="Bia mộ đồng bộ" value={data.notes.tombstones} note="ghi chú đã xóa vĩnh viễn" />
        </div>

        <div className="grid-2">
          <Card title="Bảng lớn nhất" subtitle="Gồm cả chỉ mục và TOAST">
            <BarList
              rows={data.tables.map((t) => ({
                key: t.name,
                label: <code>{t.name}</code>,
                value: t.bytes,
                hint: `~${fmtInt(t.approxRows)} dòng`,
              }))}
              format={fmtBytes}
            />
          </Card>
          <Card title="Tài khoản dùng nhiều ảnh nhất">
            <BarList
              rows={data.topUsers.map((u) => ({
                key: u.uid,
                label: <Link to={`/users/${encodeURIComponent(u.uid)}`}>{personLabel(u)}</Link>,
                value: u.bytes,
                hint: `${fmtInt(u.photos)} ảnh`,
              }))}
              format={fmtBytes}
              empty="Chưa có ảnh nào."
            />
          </Card>
        </div>

        <div className="grid-2">
          <Card title="Dọn ảnh mồ côi" subtitle="Ảnh không còn ghi chú, thẻ (chưa gỡ) hay Bản tổng hợp chuẩn nào tham chiếu">
            <div className="form-row">
              <Field label="Chỉ xét ảnh tải lên quá (ngày)" hint="Chừa thời gian cho máy offline đồng bộ ghi chú lên sau ảnh.">
                <input
                  type="number"
                  min={1}
                  max={365}
                  value={olderThanDays}
                  onChange={(e) => {
                    setOlderThanDays(Math.min(365, Math.max(1, Number(e.target.value) || 1)));
                    setPreview(null);
                  }}
                />
              </Field>
              <Button onClick={checkOrphans} busy={busy === 'dry'}>
                Kiểm tra (chạy thử)
              </Button>
            </div>
            {preview && (
              <div className="cleanup-preview">
                {preview.photos ? (
                  <>
                    <StatusTag tone="warning">
                      {fmtInt(preview.photos)} ảnh · {fmtBytes(preview.bytes)}
                    </StatusTag>
                    {preview.sample && preview.sample.length > 0 && (
                      <div className="table-wrap">
                        <table className="table compact">
                          <thead>
                            <tr>
                              <th>Chủ ảnh</th>
                              <th>Tệp</th>
                              <th className="num">Dung lượng</th>
                              <th>Tải lên</th>
                            </tr>
                          </thead>
                          <tbody>
                            {preview.sample.map((s) => (
                              <tr key={`${s.ownerUid}/${s.name}`}>
                                <td>{s.ownerEmail ?? s.ownerUid}</td>
                                <td>
                                  <code className="small">{s.name.slice(0, 13)}…</code>
                                </td>
                                <td className="num">{fmtBytes(s.bytes)}</td>
                                <td>{fmtDate(s.createdAt)}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                    <Button variant="danger" onClick={deleteOrphans} busy={busy === 'delete'}>
                      Xóa {fmtInt(preview.photos)} ảnh
                    </Button>
                  </>
                ) : (
                  <StatusTag tone="good">Không có ảnh mồ côi nào</StatusTag>
                )}
              </div>
            )}
          </Card>
          <Card title="Thùng rác quá hạn" subtitle={`Ghi chú trong thùng rác quá ${data.notes.trashDays} ngày`}>
            <p>
              Hiện có <strong>{fmtInt(data.notes.expiredTrash)}</strong> ghi chú quá hạn. Máy chủ tự dọn mỗi 6 giờ; bấm
              để dọn ngay.
            </p>
            <Button variant="danger" onClick={purgeTrash} busy={busy === 'purge'} disabled={!data.notes.expiredTrash}>
              Dọn thùng rác quá hạn
            </Button>
          </Card>
        </div>
      </div>
      {confirmDialog}
    </>
  );
}

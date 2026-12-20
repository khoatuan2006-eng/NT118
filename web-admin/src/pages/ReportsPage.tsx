import { useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { api, apiBlobUrl } from '../api';
import { usePaged } from '../hooks';
import { fmtDateTime, fmtInt, fmtRelative, personLabel } from '../format';
import { Badge, Button, Empty, ErrorBox, LoadMore, PageHeader, Segmented, StatusTag, useAction, useConfirm } from '../ui';
import type { Report, ReportAction, ReportStatus, TargetType } from '../types';

const TARGET_LABELS: Record<TargetType, string> = { post: 'Thẻ ghi chú', comment: 'Bình luận', space: 'Phòng' };
const ACTION_LABELS: Record<ReportAction, string> = {
  none: 'Không thay đổi nội dung',
  remove_content: 'Đã gỡ nội dung',
  lock_space: 'Đã khóa phòng',
};

/** Ảnh cần đăng nhập: tải bằng token rồi gắn blob URL. */
function ReportPhoto({ reportId, name }: { reportId: string; name: string }) {
  const [src, setSrc] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    const controller = new AbortController();
    let url: string | null = null;
    apiBlobUrl(`/api/v1/admin/reports/${reportId}/photos/${name}`, controller.signal)
      .then((u) => {
        url = u;
        setSrc(u);
      })
      .catch(() => !controller.signal.aborted && setFailed(true));
    return () => {
      controller.abort();
      if (url) URL.revokeObjectURL(url);
    };
  }, [reportId, name]);
  if (failed) return <span className="photo-missing">Ảnh không còn trên máy chủ</span>;
  if (!src) return <span className="photo-missing">Đang tải ảnh…</span>;
  return (
    <a href={src} target="_blank" rel="noreferrer">
      <img className="report-photo" src={src} alt="Ảnh trong nội dung bị báo cáo" />
    </a>
  );
}

function ReportCard({ report, onDone }: { report: Report; onDone: (updated: Report, affected: number) => void }) {
  const { busy, run } = useAction();
  const [confirm, confirmDialog] = useConfirm();
  const [note, setNote] = useState('');
  const t = report.target;
  const pending = report.status === 'pending';

  async function decide(status: 'resolved' | 'dismissed', action: ReportAction, title: string, message: string) {
    const ok = await confirm({
      title,
      message: (
        <>
          <p>{message}</p>
          {report.pendingSameTarget > 1 && (
            <p className="muted">
              Quyết định áp cho cả {fmtInt(report.pendingSameTarget)} báo cáo đang chờ về cùng nội dung này.
            </p>
          )}
        </>
      ),
      confirmLabel: title,
      danger: action !== 'none',
    });
    if (!ok) return;
    const result = await run(
      status + action,
      () =>
        api<{ report: Report; affected: number }>(`/api/v1/admin/reports/${report.id}`, {
          method: 'PATCH',
          body: { status, action, ...(note.trim() && { note: note.trim() }) },
        }),
      'Đã xử lý báo cáo.',
    );
    if (result) onDone(result.report, result.affected);
  }

  return (
    <article className={`card report ${pending ? '' : 'is-closed'}`}>
      <div className="report-head">
        <div className="tags">
          <Badge kind="outline">{TARGET_LABELS[t.type]}</Badge>
          {report.space && (
            <Link to={`/spaces/${report.space.id}`} className="muted">
              {report.space.name}
            </Link>
          )}
          {report.space?.isLocked && <StatusTag tone="critical">Phòng đang khóa</StatusTag>}
          {pending && report.pendingSameTarget > 1 && (
            <StatusTag tone="warning">{fmtInt(report.pendingSameTarget)} người cùng báo cáo</StatusTag>
          )}
        </div>
        <span className="muted small" title={fmtDateTime(report.createdAt)}>
          {fmtRelative(report.createdAt)}
        </span>
      </div>

      <p className="report-reason">
        <span className="muted">
          {personLabel(report.reporter)} báo cáo:
        </span>{' '}
        “{report.reason}”
      </p>

      <div className="report-target">
        <div className="muted small">
          {t.type === 'comment' ? 'Bình luận dưới thẻ' : t.type === 'post' ? 'Thẻ' : 'Phòng'}
          {t.title ? ` “${t.title}”` : ''} · tác giả{' '}
          {t.author ? <Link to={`/users/${encodeURIComponent(t.author.uid)}`}>{personLabel(t.author)}</Link> : '—'}
          {t.removed && t.type !== 'space' && (
            <>
              {' '}
              · <StatusTag tone="neutral">Đã gỡ</StatusTag>
            </>
          )}
          {!t.exists && ' · nội dung không còn tồn tại'}
        </div>
        {/* Nội dung hiển thị dạng chữ thuần (không render HTML/Markdown) để không chạy mã lạ. */}
        {t.content ? <pre className="report-content">{t.content}</pre> : <Empty>(Không có nội dung)</Empty>}
        {t.photos.length > 0 && (
          <div className="report-photos">
            {t.photos.map((name) => (
              <ReportPhoto key={name} reportId={report.id} name={name} />
            ))}
          </div>
        )}
      </div>

      {pending ? (
        <div className="report-actions">
          <input
            type="text"
            placeholder="Ghi chú xử lý (không bắt buộc)"
            maxLength={1000}
            value={note}
            onChange={(e) => setNote(e.target.value)}
            aria-label="Ghi chú xử lý"
          />
          <Button
            onClick={() => decide('dismissed', 'none', 'Bỏ qua báo cáo', 'Nội dung không vi phạm, giữ nguyên.')}
            busy={busy === 'dismissednone'}
          >
            Bỏ qua
          </Button>
          <Button
            onClick={() =>
              decide('resolved', 'none', 'Đánh dấu đã xử lý', 'Ghi nhận đã xử lý mà không thay đổi nội dung (vd. đã nhắc nhở).')
            }
            busy={busy === 'resolvednone'}
          >
            Đã xử lý
          </Button>
          {t.type !== 'space' && (
            <Button
              variant="danger"
              disabled={!t.exists || Boolean(t.removed)}
              onClick={() =>
                decide(
                  'resolved',
                  'remove_content',
                  t.type === 'post' ? 'Gỡ thẻ' : 'Gỡ bình luận',
                  'Nội dung bị ẩn khỏi phòng với mọi thành viên (xóa mềm, vẫn lưu để đối chiếu).',
                )
              }
              busy={busy === 'resolvedremove_content'}
            >
              {t.type === 'post' ? 'Gỡ thẻ' : 'Gỡ bình luận'}
            </Button>
          )}
          {report.space && (
            <Button
              variant="danger"
              disabled={Boolean(report.space.isLocked)}
              onClick={() =>
                decide(
                  'resolved',
                  'lock_space',
                  'Khóa phòng',
                  `Phòng “${report.space?.name}” chỉ còn xem được. Ghi chú xử lý (nếu có) là lý do khóa hiện cho thành viên.`,
                )
              }
              busy={busy === 'resolvedlock_space'}
            >
              Khóa phòng
            </Button>
          )}
        </div>
      ) : (
        <p className="report-resolution">
          <StatusTag tone={report.status === 'resolved' ? 'good' : 'neutral'}>
            {report.status === 'resolved' ? 'Đã xử lý' : 'Đã bỏ qua'}
          </StatusTag>{' '}
          {ACTION_LABELS[report.action ?? 'none']} · {personLabel(report.resolvedBy)} · {fmtDateTime(report.resolvedAt)}
          {report.resolutionNote && <span className="muted"> · “{report.resolutionNote}”</span>}
        </p>
      )}
      {confirmDialog}
    </article>
  );
}

export function ReportsPage() {
  const [params, setParams] = useSearchParams();
  const status = (params.get('status') as ReportStatus) || 'pending';
  const targetType = params.get('targetType') || '';
  const spaceId = params.get('spaceId') || '';
  const list = usePaged<Report>('/api/v1/admin/reports', { status, targetType, spaceId, limit: 20 });

  const setParam = (key: string, value: string) => {
    const next = new URLSearchParams(params);
    if (value) next.set(key, value);
    else next.delete(key);
    setParams(next, { replace: true });
  };

  function onDone(updated: Report, affected: number) {
    // Một quyết định áp cho mọi báo cáo cùng nội dung: tải lại hàng đợi nếu có báo cáo khác bị ảnh hưởng.
    if (affected > 1) list.reload();
    else list.setItems((items) => items.map((r) => (r.id === updated.id ? updated : r)));
  }

  return (
    <>
      <PageHeader
        title="Báo cáo vi phạm"
        subtitle="Hàng đợi xếp cũ trước. Chỉ nội dung bị báo cáo trong phòng nhóm mới hiện ở đây."
      />
      <div className="filters">
        <Segmented<ReportStatus>
          label="Trạng thái"
          value={status}
          onChange={(v) => setParam('status', v === 'pending' ? '' : v)}
          options={[
            { value: 'pending', label: 'Chờ duyệt' },
            { value: 'resolved', label: 'Đã xử lý' },
            { value: 'dismissed', label: 'Đã bỏ qua' },
          ]}
        />
        <select value={targetType} onChange={(e) => setParam('targetType', e.target.value)} aria-label="Loại nội dung">
          <option value="">Mọi loại nội dung</option>
          <option value="post">Thẻ ghi chú</option>
          <option value="comment">Bình luận</option>
          <option value="space">Phòng</option>
        </select>
        {spaceId && (
          <Button variant="ghost" onClick={() => setParam('spaceId', '')}>
            Đang lọc một phòng · bỏ lọc ×
          </Button>
        )}
      </div>
      <ErrorBox error={list.error} onRetry={list.reload} />
      <div className={`reports ${list.loading && list.items.length ? 'is-busy' : ''}`}>
        {list.items.map((r) => (
          <ReportCard key={r.id} report={r} onDone={onDone} />
        ))}
      </div>
      {!list.loading && !list.items.length && (
        <Empty>{status === 'pending' ? 'Không còn báo cáo nào chờ duyệt.' : 'Chưa có báo cáo nào.'}</Empty>
      )}
      <LoadMore hasMore={list.hasMore} loading={list.loading} onClick={list.loadMore} />
    </>
  );
}

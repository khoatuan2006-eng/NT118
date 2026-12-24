import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import { useApi } from '../hooks';
import {
  AI_ACTION_LABELS,
  TOOL_LABELS,
  fmtDateTime,
  fmtInt,
  fmtMs,
  fmtPercent,
  personLabel,
  todayInZone,
} from '../format';
import { BarList, Meter, TrendCard, type SeriesDef } from '../charts';
import { Badge, Button, Card, ErrorBox, Loading, PageHeader, Segmented, StatTile, StatusTag } from '../ui';
import type { AiUsage, QuotaStatus } from '../types';

const SERIES: SeriesDef<'calls' | 'errors'>[] = [
  { key: 'calls', label: 'Lượt gọi', slot: 1 },
  { key: 'errors', label: 'Lượt lỗi', slot: 2 },
];

type Preset = '7' | '30' | '90' | 'custom';

function QuotaCard() {
  const [check, setCheck] = useState(false);
  const { data, error, loading, reload } = useApi<QuotaStatus>('/api/v1/admin/ai/quota-status', {
    check: check || undefined,
  });
  // Số liệu RPM đổi theo từng phút: tự làm mới mỗi 15 giây khi đang mở trang.
  useEffect(() => {
    const id = setInterval(reload, 15_000);
    return () => clearInterval(id);
  }, [reload]);

  const g = data?.gemini;
  return (
    <Card
      title="Khóa Gemini & hạn mức"
      subtitle={data ? `Cập nhật ${fmtDateTime(data.checkedAt)}` : undefined}
      busy={loading && Boolean(data)}
      actions={
        <Button
          variant="ghost"
          onClick={() => {
            if (check) reload();
            else setCheck(true);
          }}
          busy={loading && check}
        >
          Thử kết nối Google
        </Button>
      }
    >
      <ErrorBox error={error} onRetry={reload} />
      {!data && loading && <Loading />}
      {g && data && (
        <>
          <div className="tags spaced">
            {g.mock ? (
              <StatusTag tone="warning">Chế độ thử: chưa có GEMINI_API_KEY</StatusTag>
            ) : (
              <StatusTag tone="good">{g.keys > 1 ? `Xoay vòng ${fmtInt(g.keys)} khóa` : 'Đang dùng một khóa'}</StatusTag>
            )}
            {g.keysRejected > 0 && (
              <StatusTag tone="critical">{fmtInt(g.keysRejected)} khóa bị Google từ chối</StatusTag>
            )}
            {g.usingBackup && <StatusTag tone="warning">Đang dùng khóa dự phòng</StatusTag>}
            <Badge kind="outline">{g.hasBackupKey ? 'Có khóa dự phòng' : 'Không có khóa dự phòng'}</Badge>
            {data.reachable !== null &&
              (data.reachable ? (
                <StatusTag tone="good">Google phản hồi</StatusTag>
              ) : (
                <StatusTag tone="critical">Không gọi được Google</StatusTag>
              ))}
          </div>
          <p className="muted small">
            Model chính <code>{g.model}</code>
            {g.fallback && (
              <>
                {' '}
                · dự phòng <code>{g.fallback}</code>
              </>
            )}
          </p>
          <ul className="meter-list">
            {g.buckets.map((b) => {
              const paused = b.pausedUntil !== null;
              const ratio = b.rpm ? b.usedLastMinute / b.rpm : 0;
              const tone = paused ? 'critical' : ratio >= 0.8 ? 'warning' : 'accent';
              return (
                <li key={b.model}>
                  <span className="meter-name">
                    <code>{b.model}</code>
                    {paused && <StatusTag tone="critical">Tạm dừng tới {fmtDateTime(b.pausedUntil)}</StatusTag>}
                    {!paused && b.keysPaused > 0 && (
                      <StatusTag tone="warning">
                        {fmtInt(b.keysPaused)}/{fmtInt(g.keys)} khóa đang nghỉ
                      </StatusTag>
                    )}
                    {!paused && ratio >= 0.8 && <StatusTag tone="warning">Gần chạm hạn mức</StatusTag>}
                  </span>
                  <Meter value={b.usedLastMinute} max={b.rpm} tone={tone} label={`${b.model}: lượt gọi trong phút qua`} />
                  <span className="meter-figure">
                    {fmtInt(b.usedLastMinute)}/{fmtInt(b.rpm)} RPM
                  </span>
                </li>
              );
            })}
          </ul>
          <p className="muted small">
            60 phút qua: {fmtInt(data.lastHour.calls)} lượt, {fmtInt(data.lastHour.quota_429)} lỗi 429 (hết hạn mức),{' '}
            {fmtInt(data.lastHour.timeout_504)} lỗi 504 (quá thời gian), độ trễ TB {fmtMs(data.lastHour.avg_latency)}.
          </p>
        </>
      )}
    </Card>
  );
}

export function AiPage() {
  const [preset, setPreset] = useState<Preset>('7');
  const [from, setFrom] = useState(() => todayInZone(-6));
  const [to, setTo] = useState(() => todayInZone());
  const [action, setAction] = useState('');

  const range =
    preset === 'custom' ? { from, to } : { from: todayInZone(1 - Number(preset)), to: todayInZone() };
  const { data, error, loading, reload } = useApi<AiUsage>('/api/v1/admin/ai/usage', { ...range, action });
  const t = data?.totals;

  return (
    <>
      <PageHeader title="Giám sát AI" subtitle="Tải AI theo ngày, tính năng, công cụ Agent, mã lỗi và tài khoản dùng nhiều." />
      <div className="filters">
        <Segmented<Preset>
          label="Khoảng thời gian"
          value={preset}
          onChange={setPreset}
          options={[
            { value: '7', label: '7 ngày' },
            { value: '30', label: '30 ngày' },
            { value: '90', label: '90 ngày' },
            { value: 'custom', label: 'Tùy chọn' },
          ]}
        />
        {preset === 'custom' && (
          <>
            <input type="date" value={from} max={to} onChange={(e) => setFrom(e.target.value)} aria-label="Từ ngày" />
            <input type="date" value={to} min={from} onChange={(e) => setTo(e.target.value)} aria-label="Đến ngày" />
          </>
        )}
        <select value={action} onChange={(e) => setAction(e.target.value)} aria-label="Tính năng">
          <option value="">Mọi tính năng</option>
          {Object.entries(AI_ACTION_LABELS).map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
      </div>
      <ErrorBox error={error} onRetry={reload} />
      {!data && loading && <Loading />}
      {data && t && (
        <div className={loading ? 'is-busy' : ''}>
          <div className="kpis">
            <StatTile label="Lượt gọi" value={t.calls} />
            <StatTile
              label="Tỉ lệ lỗi"
              display={fmtPercent(t.errorRate)}
              status={{
                tone: t.errorRate < 0.05 ? 'good' : t.errorRate < 0.15 ? 'warning' : 'critical',
                text: `${fmtInt(t.errors)} lượt lỗi`,
              }}
            />
            <StatTile label="Độ trễ trung bình" display={fmtMs(t.avg_latency)} note={`p95 ${fmtMs(t.p95_latency)}`} />
            <StatTile label="Tài khoản dùng AI" value={t.users} />
          </div>

          <div className="grid-2">
            <TrendCard
              title="Lượt gọi AI theo ngày"
              subtitle={`${data.from} → ${data.to} · ${data.timezone}`}
              data={data.series}
              series={SERIES}
              busy={loading}
            />
            <QuotaCard />
            <Card title="Theo tính năng">
              <BarList
                rows={data.byAction.map((a) => ({
                  key: a.action,
                  label: AI_ACTION_LABELS[a.action] ?? a.action,
                  value: a.calls,
                  hint: `${fmtInt(a.errors)} lỗi · trễ TB ${fmtMs(a.avg_latency)}`,
                }))}
              />
            </Card>
            <Card title="Công cụ Agent gọi nhiều nhất" subtitle="Rê chuột để xem số lần lỗi và thời gian chạy">
              <BarList
                rows={data.topTools.map((tool) => ({
                  key: tool.tool,
                  label: (
                    <>
                      {TOOL_LABELS[tool.tool] ?? tool.tool} <code className="muted small">{tool.tool}</code>
                    </>
                  ),
                  value: tool.calls,
                  hint: `${fmtInt(tool.failures)} lần lỗi · TB ${fmtMs(tool.avg_ms)}`,
                }))}
                empty="Chưa có lượt chạy Agent nào."
              />
            </Card>
            <Card title="Mã trạng thái" subtitle="429 = hết hạn mức Gemini, 504 = quá thời gian">
              <BarList
                rows={data.byStatus.map((s) => ({
                  key: `${s.statusCode}-${s.errorCode ?? ''}`,
                  label: (
                    <>
                      <code>{s.statusCode}</code> {s.errorCode ?? (s.statusCode < 400 ? 'Thành công' : '')}
                    </>
                  ),
                  value: s.calls,
                }))}
              />
            </Card>
            <Card title="Tài khoản gọi nhiều nhất" subtitle="Phát hiện tài khoản spam AI">
              <BarList
                rows={data.topUsers.map((u) => ({
                  key: u.uid,
                  label: <Link to={`/users/${encodeURIComponent(u.uid)}`}>{personLabel(u)}</Link>,
                  value: u.calls,
                  hint: `${fmtInt(u.errors)} lỗi`,
                }))}
              />
            </Card>
            <Card title="@Skill được dùng">
              <BarList
                rows={data.skills.map((s) => ({ key: s.slug, label: <code>@{s.slug}</code>, value: s.calls }))}
                empty="Chưa có lượt dùng @Skill nào."
              />
            </Card>
            <Card title="Model đã phục vụ">
              <BarList rows={data.models.map((m) => ({ key: m.model, label: <code>{m.model}</code>, value: m.calls }))} />
            </Card>
          </div>
        </div>
      )}
    </>
  );
}

import { useState } from 'react';
import { Link } from 'react-router';
import { useApi } from '../hooks';
import { fmtBytes, fmtDateTime, fmtInt, fmtPercent } from '../format';
import { TrendCard, type SeriesDef } from '../charts';
import { ErrorBox, Loading, PageHeader, Segmented, StatTile } from '../ui';
import type { DayPoint, Overview } from '../types';

const USER_SERIES: SeriesDef<keyof DayPoint & ('newUsers' | 'activeUsers')>[] = [
  { key: 'activeUsers', label: 'Tài khoản hoạt động', slot: 1 },
  { key: 'newUsers', label: 'Tài khoản mới', slot: 2 },
];
const CONTENT_SERIES: SeriesDef<'notesCreated' | 'postsCreated'>[] = [
  { key: 'notesCreated', label: 'Ghi chú mới', slot: 1 },
  { key: 'postsCreated', label: 'Thẻ trong phòng nhóm', slot: 2 },
];
const AI_SERIES: SeriesDef<'aiCalls' | 'aiErrors'>[] = [
  { key: 'aiCalls', label: 'Lượt gọi AI', slot: 1 },
  { key: 'aiErrors', label: 'Lượt lỗi', slot: 2 },
];

export function DashboardPage() {
  const [days, setDays] = useState<7 | 30>(7);
  const { data, error, loading, reload } = useApi<Overview>('/api/v1/admin/stats/overview', { days });
  const k = data?.kpis;
  const errorTone = !k || k.aiErrorRate < 0.05 ? 'good' : k.aiErrorRate < 0.15 ? 'warning' : 'critical';

  return (
    <>
      <PageHeader
        title="Tổng quan"
        subtitle={data ? `Cập nhật ${fmtDateTime(data.generatedAt)} · múi giờ ${data.timezone}` : undefined}
      />
      <div className="filters">
        <Segmented<7 | 30>
          label="Khoảng thời gian"
          value={days}
          onChange={setDays}
          options={[
            { value: 7, label: '7 ngày qua' },
            { value: 30, label: '30 ngày qua' },
          ]}
        />
      </div>
      <ErrorBox error={error} onRetry={reload} />
      {!data && loading && <Loading />}
      {data && k && (
        <div className={loading ? 'is-busy' : ''}>
          <div className="kpis">
            <StatTile label="Tổng tài khoản" value={k.totalUsers} note={`${fmtInt(k.adminUsers)} quản trị viên`} />
            <StatTile label={`Tài khoản mới (${days} ngày)`} value={k.newUsers} />
            <StatTile
              label={`Đăng nhập/đồng bộ (${days} ngày)`}
              value={k.activeUsers}
              note={`${fmtInt(k.activeDevices)} thiết bị đang đăng nhập`}
            />
            <StatTile label="Ghi chú" value={k.totalNotes} note={`${fmtInt(k.trashedNotes)} trong thùng rác`} />
            <StatTile
              label="Phòng hoạt động"
              value={k.activeSpaces}
              note={`${fmtInt(k.totalSpaces)} phòng · ${fmtInt(k.totalPosts)} thẻ`}
            />
            <StatTile
              label="Ảnh trong PostgreSQL"
              display={fmtBytes(k.photoBytes)}
              note={`${fmtInt(k.photoCount)} ảnh`}
            />
            <StatTile
              label={`Lượt gọi AI (${days} ngày)`}
              value={k.aiCalls}
              status={{ tone: errorTone, text: `Lỗi ${fmtPercent(k.aiErrorRate)}` }}
            />
            <StatTile
              label="Báo cáo chờ duyệt"
              value={k.pendingReports}
              status={
                k.pendingReports
                  ? { tone: 'warning', text: 'Cần xử lý' }
                  : { tone: 'good', text: 'Không còn tồn đọng' }
              }
              note={k.pendingReports ? <Link to="/reports">Mở hàng đợi →</Link> : undefined}
            />
            <StatTile label="Tài khoản bị khóa" value={k.lockedUsers} />
          </div>

          <div className="grid-2">
            <TrendCard
              title="Người dùng"
              subtitle="Hoạt động = có đăng nhập hoặc làm mới phiên trong ngày"
              data={data.series}
              series={USER_SERIES}
              busy={loading}
            />
            <TrendCard title="Nội dung mới" data={data.series} series={CONTENT_SERIES} busy={loading} />
            <TrendCard
              title="Tải AI"
              subtitle="Mọi tính năng AI và Agent"
              data={data.series}
              series={AI_SERIES}
              busy={loading}
            />
          </div>
        </div>
      )}
    </>
  );
}

/** Định dạng số, dung lượng, thời gian theo tiếng Việt. */

let timeZone = 'Asia/Ho_Chi_Minh';
export const setTimeZone = (tz: string) => {
  timeZone = tz;
};

const integer = new Intl.NumberFormat('vi-VN');
const compact = new Intl.NumberFormat('vi-VN', { notation: 'compact', maximumFractionDigits: 1 });
const percent = new Intl.NumberFormat('vi-VN', { style: 'percent', maximumFractionDigits: 1 });

export const fmtInt = (n: number | null | undefined) => integer.format(n ?? 0);
/** 1.284 / 12,9 N / 4,2 Tr: dùng cho ô KPI và nhãn trục. */
export const fmtCompact = (n: number) => (Math.abs(n) < 10_000 ? integer.format(n) : compact.format(n));
export const fmtPercent = (ratio: number) => percent.format(ratio);

export function fmtBytes(bytes: number | null | undefined) {
  const n = bytes ?? 0;
  if (n < 1024) return `${integer.format(n)} B`;
  const units = ['KB', 'MB', 'GB', 'TB'];
  let value = n / 1024;
  let unit = 0;
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit++;
  }
  const digits = value < 10 ? 1 : 0;
  return `${new Intl.NumberFormat('vi-VN', { maximumFractionDigits: digits }).format(value)} ${units[unit]}`;
}

export const fmtMs = (ms: number) => (ms >= 1000 ? `${(ms / 1000).toLocaleString('vi-VN', { maximumFractionDigits: 1 })} s` : `${fmtInt(ms)} ms`);

export function fmtDateTime(ms: number | null | undefined) {
  if (!ms) return '—';
  return new Intl.DateTimeFormat('vi-VN', { timeZone, dateStyle: 'short', timeStyle: 'short' }).format(ms);
}

export function fmtDate(ms: number | null | undefined) {
  if (!ms) return '—';
  return new Intl.DateTimeFormat('vi-VN', { timeZone, day: '2-digit', month: '2-digit', year: 'numeric' }).format(ms);
}

/** "2026-12-19" -> "19/12" (nhãn trục ngày, không đổi múi giờ vì đã là ngày theo múi giờ thống kê). */
export function fmtDay(day: string, withYear = false) {
  const [y, m, d] = day.split('-');
  return withYear ? `${d}/${m}/${y}` : `${d}/${m}`;
}

const rtf = new Intl.RelativeTimeFormat('vi-VN', { numeric: 'auto' });
export function fmtRelative(ms: number | null | undefined) {
  if (!ms) return '—';
  const diff = (ms - Date.now()) / 1000;
  const abs = Math.abs(diff);
  if (abs < 60) return rtf.format(Math.round(diff), 'second');
  if (abs < 3600) return rtf.format(Math.round(diff / 60), 'minute');
  if (abs < 86400) return rtf.format(Math.round(diff / 3600), 'hour');
  if (abs < 86400 * 45) return rtf.format(Math.round(diff / 86400), 'day');
  return fmtDate(ms);
}

/** Ngày hôm nay (YYYY-MM-DD) theo múi giờ thống kê, dùng cho bộ lọc khoảng ngày. */
export function todayInZone(offsetDays = 0) {
  const parts = new Intl.DateTimeFormat('en-CA', { timeZone, year: 'numeric', month: '2-digit', day: '2-digit' })
    .format(Date.now())
    .split('-')
    .map(Number);
  const date = new Date(Date.UTC(parts[0], parts[1] - 1, parts[2] + offsetDays));
  return date.toISOString().slice(0, 10);
}

export const personLabel = (p: { email: string | null; displayName: string | null } | null) =>
  p ? p.displayName || p.email || 'Không tên' : 'Tài khoản đã xóa';

export const AI_ACTION_LABELS: Record<string, string> = {
  chat: 'Hỏi đáp',
  summarize: 'Tóm tắt',
  explain: 'Giải thích công thức',
  check: 'Soát LaTeX',
  agent_run: 'Agent',
};

export const TOOL_LABELS: Record<string, string> = {
  search_notes: 'Tìm ghi chú cũ',
  read_note: 'Đọc ghi chú',
  get_space_digest: 'Tổng hợp phòng',
  propose_note_edit: 'Đề xuất sửa (Diff)',
  propose_reminder: 'Đề xuất lịch nhắc',
};

export const AUDIT_LABELS: Record<string, string> = {
  'user.role': 'Đổi quyền tài khoản',
  'user.lock': 'Khóa tài khoản',
  'user.unlock': 'Mở khóa tài khoản',
  'user.lock_reason': 'Sửa lý do khóa',
  'user.sessions_revoke': 'Thu hồi phiên đăng nhập',
  'user.password': 'Đặt mật khẩu Web Admin',
  'user.create_admin': 'Tạo tài khoản Admin',
  'admin.login': 'Đăng nhập Web Admin',
  'space.lock': 'Khóa phòng',
  'space.unlock': 'Mở khóa phòng',
  'space.archive': 'Lưu trữ phòng',
  'space.unarchive': 'Bỏ lưu trữ phòng',
  'report.resolve': 'Xử lý báo cáo',
  'report.dismiss': 'Bỏ qua báo cáo',
  'storage.cleanup_orphan_photos': 'Dọn ảnh mồ côi',
  'storage.purge_expired_trash': 'Dọn thùng rác quá hạn',
  'skill.create': 'Tạo @Skill',
  'skill.update': 'Sửa @Skill',
  'skill.delete': 'Xóa @Skill',
};

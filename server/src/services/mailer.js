/**
 * Gửi email (hiện chỉ dùng cho mã đăng nhập).
 * - Có SMTP_HOST: gửi qua SMTP (vd. Gmail: smtp.gmail.com, cổng 587, App Password).
 * - Không có SMTP_HOST và không phải production: in thư ra console để thử trên máy dev.
 * - Production mà thiếu SMTP: trả null, API đăng nhập bằng email báo chưa cấu hình.
 */
function createMailer({
  host,
  port = 587,
  secure,
  user,
  pass,
  from,
  production = false,
  log = console,
} = {}) {
  if (host) {
    const nodemailer = require('nodemailer');
    const transport = nodemailer.createTransport({
      host,
      port,
      secure: secure ?? port === 465,
      auth: user ? { user, pass } : undefined,
      // Gmail có thể trả lời chậm; đừng giữ request của người dùng quá lâu.
      connectionTimeout: 10_000,
      greetingTimeout: 10_000,
      socketTimeout: 15_000,
    });
    return {
      kind: 'smtp',
      send: (message) => transport.sendMail({ from: from || user, ...message }),
      verify: () => transport.verify(),
    };
  }
  if (production) return null;
  return {
    kind: 'console',
    async send(message) {
      log.log(`[email] Tới ${message.to}: ${message.subject}`);
    },
    verify: async () => true,
  };
}

/** Thư chứa mã đăng nhập. Mã đặt ở đầu tiêu đề để đọc được ngay trên thông báo của điện thoại. */
function loginCodeMessage({ to, code, minutes }) {
  const text = [
    `Mã đăng nhập NoteCraft của bạn là: ${code}`,
    '',
    `Mã có hiệu lực trong ${minutes} phút và chỉ dùng được một lần.`,
    'Nếu bạn không yêu cầu mã này, hãy bỏ qua email. Không ai đăng nhập được nếu không có mã.',
    '',
    'NoteCraft',
  ].join('\n');
  const html = `<!doctype html>
<html lang="vi"><body style="font-family:Arial,sans-serif;color:#1f2937;line-height:1.6">
<p>Mã đăng nhập NoteCraft của bạn là:</p>
<p style="font-size:32px;font-weight:bold;letter-spacing:8px;margin:16px 0">${code}</p>
<p>Mã có hiệu lực trong ${minutes} phút và chỉ dùng được một lần.</p>
<p style="color:#6b7280">Nếu bạn không yêu cầu mã này, hãy bỏ qua email. Không ai đăng nhập được nếu không có mã.</p>
<p>NoteCraft</p>
</body></html>`;
  return { to, subject: `${code} là mã đăng nhập NoteCraft`, text, html };
}

module.exports = { createMailer, loginCodeMessage };

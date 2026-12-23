const { z } = require('zod');

const googleLoginSchema = z.strictObject({
  idToken: z.string().min(20).max(4096),
  deviceName: z.string().trim().min(1).max(120).optional(),
});

// Web Admin: email + mật khẩu (độ dài kiểm tra kỹ ở auth/passwords.js; ở đây chỉ chặn body quá lớn).
const adminLoginSchema = z.strictObject({
  email: z.string().trim().min(3).max(320),
  password: z.string().min(1).max(200),
  deviceName: z.string().trim().min(1).max(120).optional(),
});

// Đăng nhập bằng mã email. Chỉ kiểm tra dạng a@b.c; email được giữ đúng như người dùng gõ (đã trim).
const EMAIL_FORMAT = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const emailField = z.string().trim().min(3).max(254).regex(EMAIL_FORMAT);

const emailStartSchema = z.strictObject({
  email: emailField,
});

const emailVerifySchema = z.strictObject({
  email: emailField,
  code: z.string().regex(/^\d{6}$/),
  deviceName: z.string().trim().min(1).max(120).optional(),
});

const refreshSchema = z.strictObject({
  refreshToken: z.string().min(20).max(256),
});

const logoutBodySchema = z.strictObject({
  allDevices: z.boolean().default(false),
});

const profileSchema = z.strictObject({
  displayName: z.string().trim().min(1).max(100),
});

module.exports = {
  googleLoginSchema,
  adminLoginSchema,
  emailStartSchema,
  emailVerifySchema,
  refreshSchema,
  logoutBodySchema,
  profileSchema,
};

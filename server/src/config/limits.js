module.exports = Object.freeze({
  ai: { perIp: 60, perUidPerMinute: 12, bodyLimit: '256kb' },
  // Chặt hơn chat vì một run có thể gọi Gemini nhiều lượt; câu hỏi thường chỉ 1 lượt nên vẫn cho hỏi liên tiếp.
  agent: { perIp: 30, perUidPerMinute: 6 },
  auth: { perIp: 60, perUidPerMinute: 60, bodyLimit: '16kb' },
  // Đăng nhập Web Admin bằng mật khẩu: sai 5 lần/email hoặc 20 lần/IP trong 15 phút thì chặn tạm.
  adminLogin: { perIp: 10, maxFailuresPerEmail: 5, maxFailuresPerIp: 20, windowMs: 15 * 60_000 },
  // Đăng nhập bằng mã email: mã sống 10 phút, sai 5 lần thì khóa mã, 60 giây mới xin mã tiếp,
  // mỗi email tối đa 5 mã/giờ, mỗi IP tối đa 30 mã/giờ. perIp là số request/phút cho mỗi route.
  emailLogin: {
    perIp: 20,
    codeTtlSec: 600,
    resendSec: 60,
    maxPerHour: 5,
    maxPerIpPerHour: 30,
    maxAttempts: 5,
  },
  sync: { perIp: 480, perUidPerMinute: 120, bodyLimit: '8mb' },
  photos: { perIp: 480, perUidPerMinute: 240, maxBytes: 800 * 1024 },
  audio: { perIp: 240, perUidPerMinute: 120, maxBytes: 5 * 1024 * 1024 },
  rest: { perIp: 480, perUidPerMinute: 240, bodyLimit: '1mb' },
  // Phòng nhóm: vào phòng bằng mã có giới hạn riêng để chống dò mã.
  spaces: {
    perIp: 480,
    perUidPerMinute: 240,
    joinPerUidPerMinute: 10,
    bodyLimit: '256kb',
    maxOwned: 50,
    maxMembers: 1000,
  },
  // Agent gọi Gemini nhiều lượt trong một yêu cầu nên giới hạn chặt hơn /ai/*.
  // POST /api/v1/ai/agent/run (@Skill); khác limits.agent của Subagent (/api/v1/agent/runs).
  agentRun: { perIp: 60, perUidPerMinute: 6, bodyLimit: '256kb', budgetMs: 100_000, maxToolCallsPerStep: 4 },
  admin: { perIp: 300, perUidPerMinute: 240, bodyLimit: '64kb' },
});

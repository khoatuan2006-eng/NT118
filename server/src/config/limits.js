module.exports = Object.freeze({
  ai: { perIp: 60, perUidPerMinute: 12, bodyLimit: '256kb' },
  // Mỗi run agent tốn tới vài lượt gọi Gemini, nên giới hạn chặt hơn chat.
  agent: { perIp: 30, perUidPerMinute: 3 },
  auth: { perIp: 60, perUidPerMinute: 60, bodyLimit: '16kb' },
  sync: { perIp: 480, perUidPerMinute: 120, bodyLimit: '8mb' },
  photos: { perIp: 480, perUidPerMinute: 240, maxBytes: 800 * 1024 },
  audio: { perIp: 240, perUidPerMinute: 120, maxBytes: 5 * 1024 * 1024 },
  rest: { perIp: 480, perUidPerMinute: 240, bodyLimit: '1mb' },
});

module.exports = Object.freeze({
  ai: { perIp: 60, perUidPerMinute: 12, bodyLimit: '256kb' },
  auth: { perIp: 120, perUidPerMinute: 60, bodyLimit: '16kb' },
  legacyData: { perIp: 480, perUidPerMinute: 240, bodyLimit: '2mb', imageBytes: 800 * 1024 },
});

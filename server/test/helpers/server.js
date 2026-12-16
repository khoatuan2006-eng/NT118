const { createApp } = require('../../src/app');
const { createGemini } = require('../../src/gemini');

/** Khởi động app ở cổng ngẫu nhiên, tự đóng khi test kết thúc. Trả về base URL. */
async function startTestServer(t, options = {}) {
  const app = createApp(createGemini({ apiKey: '' }), options);
  const server = await new Promise((resolve) => {
    const s = app.listen(0, '127.0.0.1', () => resolve(s));
  });
  t.after(async () => {
    server.closeAllConnections?.();
    await new Promise((resolve) => server.close(resolve));
  });
  return `http://127.0.0.1:${server.address().port}`;
}

module.exports = { startTestServer };

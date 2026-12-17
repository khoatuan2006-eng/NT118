const { once } = require('node:events');
const { readFileSync } = require('node:fs');
const { request } = require('node:https');
const assert = require('node:assert/strict');
const { createServer } = require('../src/index');

async function check() {
  const { server, gemini } = createServer();
  const ca = readFileSync('../app/src/main/res/raw/notecraft_lan.pem');
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  function send(path, token) {
    const read = ['/api/health', '/api/ping', '/api/v1/users/me'].includes(path);
    return new Promise((resolve, reject) => {
      const req = request(
        {
          host: '127.0.0.1',
          port: server.address().port,
          servername: 'notecraft.invalid',
          ca,
          path,
          method: read ? 'GET' : 'POST',
          headers: { 'Content-Type': 'application/json', ...(token && { Authorization: 'Bearer ' + token }) },
        },
        (res) => {
          let data = '';
          res.on('data', (chunk) => (data += chunk));
          res.on('end', () => resolve({ status: res.statusCode, body: JSON.parse(data) }));
        },
      );
      req.on('error', reject);
      req.end(read ? undefined : '{}');
    });
  }
  try {
    assert.equal((await send('/api/ping')).body.name, 'NoteCraft');
    assert.ok([401, 503].includes((await send('/api/v1/users/me')).status));
    const health = await send('/api/health');
    assert.equal(health.status, 200);
    assert.equal(health.body.authRequired, !gemini.mock);
    console.log(health.body);
    if (!gemini.mock) {
      assert.equal((await send('/api/chat')).body.code, 'AUTH_REQUIRED');
      assert.equal((await send('/api/chat', 'invalid')).body.code, 'INVALID_TOKEN');
    }
    console.log('HTTPS OK');
  } finally {
    server.close();
  }
}
check().catch((err) => {
  console.error(err.code || err.name);
  process.exitCode = 1;
});

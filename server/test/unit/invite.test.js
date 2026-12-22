const test = require('node:test');
const assert = require('node:assert/strict');
const { startTestServer } = require('../helpers/server');

test('invite landing page works without signing in', async (t) => {
  const base = await startTestServer(t);
  const page = await fetch(base + '/join#L2SHB6');
  assert.equal(page.status, 200);
  assert.match(await page.text(), /join\.js/);
  assert.match(await (await fetch(base + '/join.js')).text(), /notecraft:\/\/join\//);
});

test('preview requires login and reads only the name without joining', async (t) => {
  let row = { name: 'Demo', is_locked: false, is_archived: false };
  const base = await startTestServer(t, {
    pgPool: {
      query: async (sql, values) => {
        if (sql.startsWith('SELECT role, is_locked FROM users')) {
          return { rows: [{ role: 'user', is_locked: false }] };
        }
        assert.match(sql, /^SELECT name, is_locked, is_archived FROM spaces/);
        assert.deepEqual(values, ['L2SHB6']);
        return { rows: row ? [row] : [] };
      },
    },
    tokens: { verifyAccess: () => ({ uid: 'tester' }) },
  });
  const preview = (authorization = 'Bearer test') =>
    fetch(base + '/api/v1/spaces/preview-invite', {
      method: 'POST',
      headers: { authorization, 'content-type': 'application/json' },
      body: JSON.stringify({ joinCode: 'l2s-hb6' }),
    });
  assert.equal((await preview('')).status, 401);
  assert.deepEqual(await (await preview()).json(), { name: 'Demo' });
  row.is_locked = true;
  assert.equal((await preview()).status, 403);
  row = { is_archived: true };
  assert.equal((await preview()).status, 409);
  row = null;
  assert.equal((await preview()).status, 422);
});

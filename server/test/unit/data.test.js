const { test } = require('node:test');
const assert = require('node:assert/strict');
const { once } = require('node:events');
const { randomUUID } = require('node:crypto');
const { createApp } = require('../../src/app');
const { fingerprint } = require('../../src/services/legacyNotes.service');

const note = {
  id: 'one',
  title: 'Toán',
  content: 'x² 🎓',
  category: 'A',
  pinned: true,
  isDeleted: false,
  createdAt: 1700000000000,
  updatedAt: 1700000000001,
};

async function fixture(t, db, options = {}) {
  const app = createApp(
    { mock: true },
    {
      db,
      verify: async (uid) => ({ uid, name: uid, email: uid + '@example.test' }),
      ...options,
    },
  );
  const server = app.listen(0, '127.0.0.1');
  t.after(() => server.close());
  await once(server, 'listening');
  return async (status, method, path, body, uid = 'A', extra = {}) => {
    const res = await fetch('http://127.0.0.1:' + server.address().port + '/api/' + path, {
      method,
      headers: {
        ...(uid && { authorization: 'Bearer ' + uid }),
        'content-type': Buffer.isBuffer(body) ? 'image/jpeg' : 'application/json',
        ...extra,
      },
      body: Buffer.isBuffer(body) ? body : JSON.stringify(body),
    });
    const data = res.headers.get('content-type').includes('image/jpeg')
      ? Buffer.from(await res.arrayBuffer())
      : await res.json();
    assert.equal(res.status, status, method + ' ' + path + ' ' + JSON.stringify(data).slice(0, 180));
    return data;
  };
}

test('Hash agrees with Android UTF-8 + big-endian timestamps', () => {
  assert.equal(fingerprint(note), '6f635b354818062f9562343b48e8ac278eec7a3ba8184255f3c917b1d07ae229');
});

test('Data routes require a token even with mock AI and reject owner overrides', async (t) => {
  const db = { collection: () => ({ doc: () => ({ collection: () => ({}) }) }) };
  const call = await fixture(t, db);
  for (const path of ['notes', 'images/photo.jpg', 'users/me']) await call(401, 'GET', path, undefined, null);
  await call(401, 'POST', 'sync', {}, null);
  await call(401, 'GET', 'notes', undefined, 'a/b/c');
  await call(400, 'POST', 'sync', { note: { ...note, uid: 'B' }, baseHash: '' });
  await call(400, 'POST', 'notes', { ...note, id: '../users/B' });
  await call(400, 'GET', 'notes?uid=B');
  await call(400, 'GET', 'notes?since=1&after=one');
  await call(400, 'PUT', 'users/me', { name: 'Student', role: 'admin' });
  await call(400, 'POST', 'images', Buffer.from('invalid'), 'A', { 'X-Image-Name': randomUUID() + '.jpg' });
  await call(413, 'POST', 'images', Buffer.alloc(819201));
  const limited = await fixture(t, db, { dataPerMinute: 1 });
  await limited(400, 'POST', 'notes', {});
  await limited(429, 'POST', 'notes', {});
  await limited(400, 'POST', 'notes', {}, 'B');
});

test('Missing database fails closed', async (t) => {
  const call = await fixture(t, undefined);
  await call(503, 'GET', 'notes');
  const blocked = await fixture(
    t,
    {},
    {
      ready: async () => {
        throw Error('private');
      },
    },
  );
  const result = await blocked(503, 'GET', 'notes');
  assert.equal(result.code, 'DATA_UNAVAILABLE');
  assert.doesNotMatch(JSON.stringify(result), /private/);
});

test(
  'Firestore emulator: account isolation, conflicts, pagination, trash, photos, direct access',
  {
    skip: !process.env.FIRESTORE_EMULATOR_HOST,
  },
  async (t) => {
    const host = process.env.FIRESTORE_EMULATOR_HOST;
    assert.match(host, /^127\.0\.0\.1:\d+$/);
    const { createLegacyFirestore } = require('../../src/config/legacyFirestore');
    const { db, ready } = createLegacyFirestore('demo-notecraft');
    t.after(() => db.terminate());
    const call = await fixture(t, db, { ready });
    const a = randomUUID(),
      b = randomUUID();
    const profile = await call(200, 'PUT', 'users/me', { name: 'Student' }, a);
    assert.equal(profile.uid, a);
    assert.equal((await call(200, 'GET', 'users/me', undefined, a)).name, 'Student');
    assert.equal((await call(200, 'GET', 'users/me', undefined, b)).name, b);

    const { baseHash } = await call(201, 'POST', 'notes', note, a);
    await call(409, 'POST', 'notes', note, a);
    await call(404, 'GET', 'notes/one', undefined, b);
    await call(404, 'DELETE', 'notes/one', undefined, b, { 'If-Match': baseHash });
    const sync = (value, hash) => call(200, 'POST', 'sync', { note: value, baseHash: hash }, a);
    const edit = { ...note, content: 'New version' };
    assert.equal((await sync(edit, baseHash)).action, 'WRITE');
    assert.equal((await sync(edit, baseHash)).action, 'ADOPT');
    assert.equal((await sync(note, baseHash)).action, 'KEEP_BOTH');
    assert.equal((await sync({ ...note, isDeleted: true }, baseHash)).action, 'ADOPT');
    const saved = await call(200, 'GET', 'notes/one', undefined, a);
    assert.deepEqual(saved.note, edit);
    await call(409, 'DELETE', 'notes/one', undefined, a, { 'If-Match': baseHash });
    const trash = await call(200, 'DELETE', 'notes/one', undefined, a, { 'If-Match': saved.baseHash });
    assert.equal(trash.note.isDeleted, true);
    const restored = await call(200, 'POST', 'notes/one/restore', {}, a, { 'If-Match': trash.baseHash });
    assert.equal(restored.note.isDeleted, false);
    const { id, ...fields } = note;
    await call(200, 'PUT', 'notes/one', fields, a, { 'If-Match': restored.baseHash });
    await sync({ ...note, id: 'two' }, '');
    const race = await Promise.all(
      ['first', 'second'].map((content) => sync({ ...note, content }, baseHash)),
    );
    assert.deepEqual(race.map((x) => x.action).sort(), ['KEEP_BOTH', 'WRITE']);
    for (const query of ['limit=1', 'limit=1&since=0']) {
      const first = await call(200, 'GET', 'notes?' + query, undefined, a);
      assert.ok(first.readSeconds > 0);
      const second = await call(
        200,
        'GET',
        'notes?' + query + '&' + new URLSearchParams(first.next),
        undefined,
        a,
      );
      assert.notEqual(first.items[0].id, second.items[0].id);
    }
    assert.deepEqual((await call(200, 'GET', 'notes', undefined, b)).items, []);
    const jpeg = Buffer.from([255, 216, 255, 224, 0, 0, 255, 217]);
    const name = randomUUID() + '.jpg';
    await call(201, 'POST', 'images', jpeg, a, { 'X-Image-Name': name });
    await call(409, 'POST', 'images', jpeg, a, { 'X-Image-Name': name });
    assert.deepEqual(await call(200, 'GET', 'images/' + name, undefined, a), jpeg);
    await call(404, 'GET', 'images/' + name, undefined, b);

    const url = 'http://' + host + '/v1/projects/demo-notecraft/databases/(default)/documents/users/' + a;
    const encode = (x) => Buffer.from(JSON.stringify(x)).toString('base64url');
    const now = Math.floor(Date.now() / 1000);
    const jwt =
      encode({ alg: 'none', typ: 'JWT' }) +
      '.' +
      encode({
        sub: a,
        user_id: a,
        iat: now,
        exp: now + 3600,
        aud: 'demo-notecraft',
        iss: 'https://securetoken.google.com/demo-notecraft',
        firebase: { sign_in_provider: 'custom' },
      }) +
      '.';
    for (const path of ['', '/notes/one', '/photos/' + name]) {
      const headers = { authorization: 'Bearer ' + jwt, 'content-type': 'application/json' };
      assert.equal((await fetch(url + path, { headers })).status, 403);
      assert.equal(
        (await fetch(url + path, { method: 'PATCH', headers, body: '{"fields":{}}' })).status,
        403,
      );
    }
  },
);

// Công cụ của agent trên PostgreSQL thật: chỉ đọc được ghi chú của mình hoặc đang được chia sẻ.
const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { createPool } = require('../../src/config/db');
const { runMigrations } = require('../../scripts/migrate');
const { contentHash } = require('../../src/services/sync.service');
const tools = require('../../src/agents/tools');

const DB_URL = process.env.DATABASE_URL;
const ALL = ['read_notes', 'search_notes'];

test('read_notes và search_notes tôn trọng quyền chia sẻ', async (t) => {
  await runMigrations(DB_URL);
  const pool = createPool(DB_URL);
  const run = randomUUID();
  const [a, b, c] = ['a', 'b', 'c'].map((n) => `agent-test:${n}-${run}`);
  t.after(() => pool.end().catch(() => {}));
  t.after(() => pool.query('DELETE FROM users WHERE uid = ANY($1)', [[a, b, c]]).catch(() => {}));

  for (const uid of [a, b, c]) {
    await pool.query('INSERT INTO users (uid, email) VALUES ($1, $2)', [uid, `${uid}@test.local`]);
  }
  const note = async (owner, title, content, extra = '') => {
    const id = randomUUID();
    await pool.query(
      `INSERT INTO notes (id, owner_uid, title, content, content_hash) VALUES ($1, $2, $3, $4, $5)`,
      [id, owner, title, content, contentHash(title, content)],
    );
    if (extra) await pool.query(`UPDATE notes SET ${extra} WHERE id = $1`, [id]);
    return id;
  };
  const own = await note(a, 'Định tuyến', `OSPF ${run} là giao thức trạng thái liên kết`);
  const shared = await note(b, 'Chia sẻ', `OSPF ${run} vùng backbone`);
  const revoked = await note(b, 'Đã thu hồi', `OSPF ${run} bí mật`);
  const stranger = await note(c, 'Người lạ', `OSPF ${run} của C`);
  const trashed = await note(a, 'Thùng rác', `OSPF ${run} đã xóa`, 'is_deleted = TRUE, deleted_at = NOW()');
  await pool.query(
    `INSERT INTO note_shares (note_id, owner_uid, user_uid, role) VALUES ($1, $2, $3, 'view')`,
    [shared, b, a],
  );
  await pool.query(
    `INSERT INTO note_shares (note_id, owner_uid, user_uid, role, revoked_at) VALUES ($1, $2, $3, 'view', NOW())`,
    [revoked, b, a],
  );

  const ctx = { db: pool, uid: a };
  const read = await tools.execute(
    { name: 'read_notes', args: { noteIds: [own, shared, revoked, stranger, trashed] } },
    ALL,
    ctx,
  );
  assert.equal(read.ok, true);
  assert.deepEqual(read.response.notes.map((n) => n.id).sort(), [own, shared].sort());
  assert.equal(read.response.notes.find((n) => n.id === shared).shared, true);
  assert.deepEqual(read.response.notFound.sort(), [revoked, stranger, trashed].sort());

  // Tìm không dấu: "dinh tuyen" khớp "Định tuyến"; mã run riêng để không lẫn dữ liệu khác.
  const search = await tools.execute({ name: 'search_notes', args: { query: `ospf ${run}` } }, ALL, ctx);
  assert.equal(search.ok, true);
  assert.deepEqual(search.response.results.map((r) => r.id).sort(), [own, shared].sort());
  const accent = await tools.execute({ name: 'search_notes', args: { query: 'dinh tuyen' } }, ALL, ctx);
  assert.ok(accent.response.results.some((r) => r.id === own));
});

test('propose_note_edit: cần quyền sửa, find nguyên văn và duy nhất, chỉ đề xuất', async (t) => {
  await runMigrations(DB_URL);
  const pool = createPool(DB_URL);
  const run = randomUUID();
  const [a, b] = ['a', 'b'].map((n) => `agent-edit:${n}-${run}`);
  t.after(() => pool.end().catch(() => {}));
  t.after(() => pool.query('DELETE FROM users WHERE uid = ANY($1)', [[a, b]]).catch(() => {}));
  for (const uid of [a, b]) {
    await pool.query('INSERT INTO users (uid, email) VALUES ($1, $2)', [uid, `${uid}@test.local`]);
  }
  const note = async (owner, content) => {
    const id = randomUUID();
    await pool.query(
      `INSERT INTO notes (id, owner_uid, title, content, content_hash) VALUES ($1, $2, 'T', $3, $4)`,
      [id, owner, content, contentHash('T', content)],
    );
    return id;
  };
  const own = await note(a, 'RIP tối đa 16 hop. RIP dùng UDP. RIP dùng UDP.');
  const viewOnly = await note(b, 'OSPF dùng Bellman-Ford');
  const editable = await note(b, 'OSPF dùng Bellman-Ford');
  await pool.query(
    `INSERT INTO note_shares (note_id, owner_uid, user_uid, role) VALUES ($1, $2, $3, 'view'), ($4, $2, $3, 'edit')`,
    [viewOnly, b, a, editable],
  );

  const proposals = [];
  const ctx = { db: pool, uid: a, proposals };
  const allowed = ['propose_note_edit'];
  const propose = (args) =>
    tools.execute({ name: 'propose_note_edit', args: { reason: 'sai', ...args } }, allowed, ctx);

  assert.equal((await propose({ noteId: own, find: '16 hop', replace: '15 hop' })).response.proposed, true);
  assert.match((await propose({ noteId: own, find: 'RIP dùng UDP', replace: 'x' })).response.error, /2 lần/);
  assert.match((await propose({ noteId: own, find: 'không có', replace: 'x' })).response.error, /Không thấy/);
  assert.match((await propose({ noteId: own, find: 'tối đa 16', replace: 'x' })).response.error, /chồng/);
  assert.match(
    (await propose({ noteId: viewOnly, find: 'Bellman-Ford', replace: 'Dijkstra' })).response.error,
    /quyền/,
  );
  assert.equal(
    (await propose({ noteId: editable, find: 'Bellman-Ford', replace: 'Dijkstra' })).response.proposed,
    true,
  );

  assert.deepEqual(
    proposals.map((p) => [p.id, p.noteId, p.replace]),
    [
      ['1', own, '15 hop'],
      ['2', editable, 'Dijkstra'],
    ],
  );
  const after = await pool.query('SELECT content FROM notes WHERE id = $1', [own]);
  assert.equal(after.rows[0].content, 'RIP tối đa 16 hop. RIP dùng UDP. RIP dùng UDP.'); // không sửa thật

  // Agent không khai báo đề xuất (ctx.proposals = null) thì công cụ từ chối.
  const off = await tools.execute(
    { name: 'propose_note_edit', args: { noteId: own, find: '16 hop', replace: '15', reason: 'x' } },
    allowed,
    { db: pool, uid: a, proposals: null },
  );
  assert.match(off.response.error, /không được/);
});

test('share_task, create_reminder, list_members: chỉ người trong ghi chú, chỉ đề xuất', async (t) => {
  await runMigrations(DB_URL);
  const pool = createPool(DB_URL);
  const run = randomUUID();
  const [a, b, c] = ['a', 'b', 'c'].map((n) => `agent-task:${n}-${run}`);
  t.after(() => pool.end().catch(() => {}));
  t.after(() => pool.query('DELETE FROM users WHERE uid = ANY($1)', [[a, b, c]]).catch(() => {}));
  for (const uid of [a, b, c]) {
    await pool.query('INSERT INTO users (uid, email) VALUES ($1, $2)', [uid, `${uid}@test.local`]);
  }
  const note = async (owner) => {
    const id = randomUUID();
    await pool.query(
      `INSERT INTO notes (id, owner_uid, title, content, content_hash) VALUES ($1, $2, 'Họp', 'B làm slide', $3)`,
      [id, owner, contentHash('Họp', 'B làm slide')],
    );
    return id;
  };
  const meeting = await note(a);
  const theirs = await note(c); // A chỉ được xem
  await pool.query(
    `INSERT INTO note_shares (note_id, owner_uid, user_uid, role) VALUES ($1, $2, $3, 'edit'), ($4, $5, $2, 'view')`,
    [meeting, a, b, theirs, c],
  );

  const proposals = [];
  const now = Date.parse('2026-12-19T00:00:00Z');
  const ctx = { db: pool, uid: a, proposals, now };
  const allowed = ['list_members', 'share_task', 'create_reminder'];
  const call = (name, args) => tools.execute({ name, args }, allowed, ctx);

  const members = (await call('list_members', { noteId: meeting })).response.members;
  assert.deepEqual(
    members.map((m) => [m.email, m.role]),
    [
      [`${a}@test.local`, 'owner'],
      [`${b}@test.local`, 'edit'],
    ],
  );

  const ok = await call('share_task', {
    noteId: meeting,
    assigneeEmail: `${b}@TEST.local`,
    task: 'Làm slide',
    date: '2026-12-25',
    before: true,
  });
  assert.equal(ok.response.needsApproval, true, JSON.stringify(ok));
  assert.equal(ok.response.due, '2026-12-24'); // "trước 25/12" → hạn 24/12, code tự trừ
  assert.match(
    (await call('share_task', { noteId: meeting, assigneeEmail: `${c}@test.local`, task: 'x' })).response
      .error,
    /không có trong/,
  );
  assert.match(
    (await call('share_task', { noteId: theirs, assigneeEmail: `${c}@test.local`, task: 'x' })).response
      .error,
    /quyền/,
  );
  assert.match(
    (
      await call('share_task', {
        noteId: meeting,
        assigneeEmail: `${b}@test.local`,
        task: 'Làm slide',
        date: '2026-12-25',
        before: true,
      })
    ).response.error,
    /rồi/,
  );
  await pool.query(`UPDATE notes SET content = $2 WHERE id = $1`, [
    meeting,
    'B làm slide\n- [x] Gửi biên bản (@A)',
  ]);
  assert.match(
    (await call('share_task', { noteId: meeting, assigneeEmail: `${b}@test.local`, task: 'gửi biên bản' }))
      .response.error,
    /đã có/,
  );

  assert.equal(
    (await call('create_reminder', { noteId: meeting, date: '2026-12-25', text: 'Nộp slide' })).response
      .proposed,
    true,
  );
  assert.match(
    (await call('create_reminder', { noteId: meeting, date: '2026-12-01', text: 'x' })).response.error,
    /tương lai/,
  );
  assert.match(
    (await call('create_reminder', { noteId: meeting, date: '2028-12-01', text: 'x' })).response.error,
    /một năm/,
  );

  assert.deepEqual(
    proposals.map((p) => [p.type, p.email ?? p.at]),
    [
      ['task', `${b}@test.local`],
      ['reminder', '2026-12-25T01:00:00.000Z'],
    ],
  );
});

test('assignedTasks: người được giao chỉ thấy việc đã duyệt của mình', async (t) => {
  const store = require('../../src/services/agents.service');
  await runMigrations(DB_URL);
  const pool = createPool(DB_URL);
  const run = randomUUID();
  const [a, b, c] = ['a', 'b', 'c'].map((n) => `agent-assign:${n}-${run}`);
  t.after(() => pool.end().catch(() => {}));
  t.after(() => pool.query('DELETE FROM users WHERE uid = ANY($1)', [[a, b, c]]).catch(() => {}));
  for (const uid of [a, b, c]) {
    await pool.query('INSERT INTO users (uid, email, display_name) VALUES ($1, $2, $3)', [
      uid,
      `${uid}@test.local`,
      uid.slice(13, 14),
    ]);
  }
  const noteId = randomUUID();
  await pool.query(
    `INSERT INTO notes (id, owner_uid, title, content, content_hash) VALUES ($1, $2, 'Họp', 'x', $3)`,
    [noteId, a, contentHash('Họp', 'x')],
  );
  await pool.query(
    `INSERT INTO note_shares (note_id, owner_uid, user_uid, role) VALUES ($1, $2, $3, 'view')`,
    [noteId, a, b],
  );

  const r = await store.createRun(pool, {
    id: randomUUID(),
    uid: a,
    agent: 'thu-ky',
    entry: 'direct',
    request: 'x',
    noteIds: [noteId],
    budgetLimit: 6,
    maxRunning: 2,
  });
  const outputId = randomUUID();
  const task = (id, email, text) => ({ id, noteId, email, name: null, task: text, due: '2026-12-23' });
  await store.saveOutput(pool, {
    id: outputId,
    runId: r.id,
    uid: a,
    agent: 'thu-ky',
    noteId,
    content: {
      summary: 's',
      tasks: [
        task('1', `${b}@test.local`, 'Làm slide'),
        task('2', `${b}@test.local`, 'Bị bỏ'),
        task('3', `${c}@test.local`, 'Của C'),
      ],
    },
  });
  assert.deepEqual((await store.assignedTasks(pool, b, noteId)).tasks, []); // chưa duyệt

  const decided = await store.decideOutput(pool, a, outputId, 'accepted', ['1', '3']);
  assert.deepEqual(decided.approvedIds, ['1', '3']);
  const mine = (await store.assignedTasks(pool, b, noteId)).tasks;
  assert.deepEqual(
    mine.map((x) => [x.task, x.due, x.assignedBy]),
    [['Làm slide', '2026-12-23', 'a']],
  );
  assert.deepEqual((await store.assignedTasks(pool, c, noteId)).tasks, []); // C không đọc được ghi chú

  await pool.query('UPDATE note_shares SET revoked_at = NOW() WHERE note_id = $1', [noteId]);
  assert.deepEqual((await store.assignedTasks(pool, b, noteId)).tasks, []); // bị thu hồi
});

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
    assignee: `${b}@TEST.local`,
    task: 'Làm slide',
    date: '2026-12-25',
    before: true,
  });
  assert.equal(ok.response.needsApproval, true, JSON.stringify(ok));
  assert.equal(ok.response.due, '2026-12-24'); // "trước 25/12" → hạn 24/12, code tự trừ
  assert.match(
    (await call('share_task', { noteId: meeting, assignee: `${c}@test.local`, task: 'x' })).response.error,
    /không khớp đúng một người.*một trong/,
  );
  // Tên cũng được, không cần đúng dấu; thiếu tên hoặc trùng tên thì báo danh sách để chọn, không đoán.
  await pool.query('UPDATE users SET display_name = $2 WHERE uid = $1', [b, 'Hậu Đỗ']);
  const named = await call('share_task', { noteId: meeting, assignee: 'hau do', task: 'Đặt phòng' });
  assert.equal(named.response.proposed, true, JSON.stringify(named));
  assert.equal(proposals.pop().email, `${b}@test.local`);
  assert.match(
    (await call('share_task', { noteId: meeting, task: 'Đặt phòng' })).response.error,
    /Thiếu assignee.*Hậu Đỗ/,
  );
  await pool.query('UPDATE users SET display_name = $2 WHERE uid = $1', [a, 'Hậu Đỗ']);
  assert.match(
    (await call('share_task', { noteId: meeting, assignee: 'Hậu Đỗ', task: 'Đặt phòng' })).response.error,
    /không khớp đúng một người/,
  );
  assert.match(
    (await call('share_task', { noteId: theirs, assignee: `${c}@test.local`, task: 'x' })).response.error,
    /quyền/,
  );
  assert.match(
    (
      await call('share_task', {
        noteId: meeting,
        assignee: `${b}@test.local`,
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
    (await call('share_task', { noteId: meeting, assignee: `${b}@test.local`, task: 'gửi biên bản' }))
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

  // Ghi chú đã có đúng lời nhắc đó: không đề xuất lại.
  await pool.query('UPDATE notes SET reminder_at = $2 WHERE id = $1', [meeting, '2026-12-26T01:00:00Z']);
  assert.match(
    (await call('create_reminder', { noteId: meeting, date: '2026-12-26', text: 'x' })).response.error,
    /đã có sẵn/,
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

test('tìm ghi chú bằng câu tự nhiên, ghi chú liên quan và ghi chú gợi ý cho điều phối viên', async (t) => {
  await runMigrations(DB_URL);
  const pool = createPool(DB_URL);
  const uid = `agent-find:${randomUUID()}`;
  const other = `agent-find-other:${randomUUID()}`;
  t.after(() => pool.end().catch(() => {}));
  t.after(() => pool.query('DELETE FROM users WHERE uid = ANY($1)', [[uid, other]]).catch(() => {}));
  for (const u of [uid, other]) {
    await pool.query('INSERT INTO users (uid, email) VALUES ($1, $2)', [u, `${u}@test.local`]);
  }
  const note = async (title, content, owner = uid) => {
    const id = randomUUID();
    await pool.query(
      'INSERT INTO notes (id, owner_uid, title, content, content_hash) VALUES ($1, $2, $3, $4, $5)',
      [id, owner, title, content, contentHash(title, content)],
    );
    return id;
  };
  const ospf = await note('Định tuyến OSPF', 'OSPF dùng thuật toán Dijkstra, có vùng backbone');
  const review = await note('Ôn thi Mạng máy tính', 'TCP, UDP và định tuyến OSPF');
  const cooking = await note('Công thức phở bò', "Nước dùng ninh 6 tiếng, l'eau");
  const memory = await note('@Memory', 'Tôi học mạng máy tính, OSPF');
  await note('Định tuyến OSPF', 'của người khác', other);

  const ctx = { db: pool, uid };
  const search = async (query) =>
    (await tools.execute({ name: 'search_notes', args: { query } }, ALL, ctx)).response.results.map(
      (r) => r.id,
    );
  assert.equal((await search('ôn thi môn mạng máy tính'))[0], review);
  assert.ok((await search('lỗi ghi chú OSPF của tôi')).includes(ospf));
  assert.deepEqual(await search('blockchain ethereum'), []);
  // Ký tự đặc biệt không làm hỏng câu truy vấn.
  for (const q of ["l'eau \\ phở", "';--", "a & | ! ( ) : * '", '\\', 'https://a.b/c?d=1']) await search(q);
  assert.ok((await search("l'eau phở")).includes(cooking));

  // Ghi chú cùng chủ đề: có toàn văn, không gồm chính ghi chú nguồn hay ghi chú của người khác.
  const related = await tools.relatedNotes(ctx, [ospf], 3);
  assert.ok(related.some((n) => n.id === review && n.content.includes('UDP')));
  assert.ok(related.every((n) => n.id !== ospf && n.id !== cooking && n.content !== 'của người khác'));

  const open = await tools.candidateNotes(ctx, 'Kiểm tra giúp mình ghi chú OSPF');
  assert.equal(open.matches[0].id, ospf);
  const all = [...open.matches, ...open.recent].map((n) => n.id);
  assert.equal(new Set(all).size, all.length);
  assert.ok(all.includes(cooking) && !all.includes(memory));
  // Ghi chú đáng chú ý có sẵn toàn văn để trả lời ngay; ghi chú quá dài thì chỉ có đoạn trích.
  assert.ok(open.matches[0].content.includes('OSPF') && !('excerpt' in open.matches[0]));
  await pool.query('UPDATE notes SET content = $2 WHERE id = $1', [cooking, 'phở '.repeat(5000)]);
  const long = await tools.candidateNotes(ctx, 'phở');
  const shown = [...long.matches, ...long.recent].find((n) => n.id === cooking);
  assert.ok(shown.excerpt.length <= 240 && !('content' in shown));
  // Nhiều ghi chú: ghi chú ngoài phần khớp và phần gần đây vẫn có tiêu đề, để liệt kê không sót.
  const folder = randomUUID();
  await pool.query("INSERT INTO folders (id, owner_uid, name) VALUES ($1, $2, 'Học kỳ 1')", [folder, uid]);
  const extra = [];
  for (let i = 0; i < 25; i++) extra.push(await note(`Bài ${i}`, `nội dung ${i}`));
  await pool.query("UPDATE notes SET folder_id = $2, updated_at = now() - interval '1 day' WHERE id = $1", [
    extra[0],
    folder,
  ]);
  await pool.query("UPDATE notes SET title = '', updated_at = now() - interval '1 day' WHERE id = $1", [
    extra[1],
  ]);
  const many = await tools.candidateNotes(ctx, 'các bài học tôi đã học');
  const listed = [...many.matches, ...many.recent, ...many.others].map((n) => n.id);
  assert.equal(new Set(listed).size, listed.length);
  assert.ok([ospf, review, cooking, ...extra].every((id) => listed.includes(id)));
  assert.ok(!listed.includes(memory) && listed.length === 28 && !('notListed' in many));
  const everyOther = new Map(many.others.map((n) => [n.id, n]));
  assert.equal(everyOther.get(extra[0]).folder, 'Học kỳ 1');
  assert.equal(everyOther.get(extra[1]).title, 'nội dung 1');
  const picked = await tools.candidateNotes(ctx, 'bất kỳ', [cooking, randomUUID()]);
  assert.deepEqual(
    picked.selected.map((n) => n.id),
    [cooking],
  );
});

test('Hỏi agent đọc nội dung phòng: đúng những gì mở phòng xem được, rời phòng là hết', async (t) => {
  await runMigrations(DB_URL);
  const pool = createPool(DB_URL);
  const run = randomUUID();
  const [an, lan, out] = ['an', 'lan', 'ngoai'].map((n) => `agent-room:${n}-${run}`);
  t.after(() => pool.end().catch(() => {}));
  t.after(() => pool.query('DELETE FROM users WHERE uid = ANY($1)', [[an, lan, out]]).catch(() => {}));
  for (const [uid, name] of [
    [an, 'An'],
    [lan, 'Lan'],
    [out, 'Người ngoài'],
  ]) {
    await pool.query('INSERT INTO users (uid, email, display_name) VALUES ($1, $2, $3)', [
      uid,
      `${uid}@test.local`,
      name,
    ]);
  }
  const note = async (owner, title, content) => {
    const id = randomUUID();
    await pool.query(
      'INSERT INTO notes (id, owner_uid, title, content, content_hash) VALUES ($1, $2, $3, $4, $5)',
      [id, owner, title, content, contentHash(title, content)],
    );
    return id;
  };
  const [space, session] = [randomUUID(), randomUUID()];
  await pool.query(
    "INSERT INTO spaces (id, owner_uid, name, join_code) VALUES ($1, $2, 'Nhóm triển khai', $3)",
    [space, an, run.slice(0, 6).toUpperCase()],
  );
  await pool.query(
    "INSERT INTO space_members (space_id, user_uid, role) VALUES ($1, $2, 'host'), ($1, $3, 'member')",
    [space, an, lan],
  );
  await pool.query(
    "INSERT INTO space_sessions (id, space_id, created_by, title) VALUES ($1, $2, $3, 'Họp máy chủ')",
    [session, space, an],
  );
  const post = async (author, noteId, visibility, content = '') => {
    const id = randomUUID();
    await pool.query(
      `INSERT INTO space_posts (id, session_id, author_uid, source_note_id, visibility, content)
       VALUES ($1, $2, $3, $4, $5, $6)`,
      [id, session, author, noteId, visibility, content],
    );
    return id;
  };
  const lanNote = await note(lan, 'Lan ghi', 'cổng máy chủ là 8443');
  const anNote = await note(an, 'An ghi', 'họp máy chủ: tạo máy ảo');
  const shared = await post(lan, lanNote, 'room');
  await post(an, anNote, 'room');
  const quick = await post(lan, null, null, 'thẻ nhanh: máy chủ đặt ở Singapore');

  const ask = async (uid, request) => {
    const ctx = { db: pool, uid, roomIds: new Map(), knownIds: new Map() };
    return { ctx, rooms: (await tools.candidateNotes(ctx, request)).rooms };
  };
  const texts = async (uid) =>
    ((await ask(uid, 'họp máy chủ')).rooms?.posts ?? []).map((p) => p.content).sort();
  const { ctx, rooms } = await ask(an, 'cổng trong cuộc họp máy chủ là gì');
  assert.equal(rooms.userName, 'An');
  assert.deepEqual(
    rooms.sessions.map((s) => [s.room, s.session]),
    [['Nhóm triển khai', 'Họp máy chủ']],
  );
  const mine = rooms.posts.find((p) => p.content.includes('8443'));
  assert.deepEqual([mine.id, mine.author, mine.session], [shared, 'Lan', 'Họp máy chủ']);
  // Ghi chú của chính An đã nằm trong matches nên không lặp lại ở phần phòng.
  assert.ok(!rooms.posts.some((p) => p.content.includes('máy ảo')));
  assert.deepEqual(await texts(an), ['cổng máy chủ là 8443', 'thẻ nhanh: máy chủ đặt ở Singapore']);

  // Đọc lại theo id và tìm thêm cũng qua đúng quyền đó; người ngoài biết id cũng không đọc được.
  const ALL = ['read_notes', 'search_notes', 'delegate'];
  const read = await tools.execute({ name: 'read_notes', args: { noteIds: [quick] } }, ALL, ctx);
  assert.match(read.response.roomPosts[0].content, /Singapore/);
  assert.deepEqual(read.response.notFound, []);
  const outsider = { db: pool, uid: out, roomIds: new Map([[shared, 'x']]), knownIds: new Map() };
  const stolen = await tools.execute({ name: 'read_notes', args: { noteIds: [shared] } }, ALL, outsider);
  assert.ok(!stolen.response.roomPosts && stolen.response.notFound.includes(shared));
  assert.equal((await ask(out, 'họp máy chủ')).rooms, undefined);
  // Agent con không có roomIds: tìm ghi chú không kèm nội dung phòng.
  const plainSearch = await tools.execute({ name: 'search_notes', args: { query: 'máy chủ' } }, ALL, {
    db: pool,
    uid: an,
  });
  assert.ok(!plainSearch.response.roomPosts);

  // Giao việc: id thẻ được tách khỏi id ghi chú; nhắc hẹn thì phải có ghi chú trong sổ.
  const given = [];
  ctx.delegate = async (args) => (given.push(args), { status: 'done' });
  const delegate = (agent, wants, noteIds) =>
    tools.execute(
      {
        name: 'delegate',
        args: { agent, wants, noteIds, objective: 'x', outputFormat: 'x', boundaries: 'x' },
      },
      ALL,
      ctx,
    );
  await delegate('hoc-tap', ['cau_hoi_on'], [shared, anNote]);
  assert.deepEqual([given[0].noteIds, given[0].postIds], [[anNote], [shared]]);
  const refused = await delegate('thu-ky', ['loi_nhac'], [shared]);
  assert.equal(refused.response.status, 'refused');
  assert.match(refused.response.error, /Lưu về sổ/);
  assert.equal(given.length, 1);

  // Lan đổi chế độ là An hết đọc ngay, kể cả bằng id đã có.
  for (const visibility of ['ai', 'private']) {
    await pool.query('UPDATE space_posts SET visibility = $2 WHERE id = $1', [shared, visibility]);
    assert.deepEqual(await texts(an), ['thẻ nhanh: máy chủ đặt ở Singapore'], visibility);
    assert.deepEqual(await tools.readRoomPosts(ctx, [shared]), [], visibility);
  }
  await pool.query("UPDATE space_posts SET visibility = 'room' WHERE id = $1", [shared]);
  // Bản chung đã công bố thì cả phòng đọc được.
  await pool.query("UPDATE space_sessions SET master_markdown = 'Chốt: máy chủ chạy Ubuntu' WHERE id = $1", [
    session,
  ]);
  assert.ok((await texts(lan)).includes('Chốt: máy chủ chạy Ubuntu'));
  // Rời phòng là hết quyền.
  await pool.query('DELETE FROM space_members WHERE space_id = $1 AND user_uid = $2', [space, lan]);
  assert.deepEqual(await texts(lan), []);
  assert.deepEqual(await tools.readRoomPosts({ ...ctx, uid: lan }, [quick, session]), []);
});

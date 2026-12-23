// Độ bền của "Hỏi agent": không mất phần đã làm, chờ hạn mức, không để một agent chặn agent khác.
const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const store = require('../../src/services/agents.service');
const { narrow } = require('../../src/agents/definitions/shape');
const { AGENTS } = require('../../src/agents');
const { createExecutor } = require('../../src/agents/executor');
const { runAgent, createBudget, childBudget, createPatience } = require('../../src/agents/runner');
const tools = require('../../src/agents/tools');
const { createGemini, GeminiError } = require('../../src/gemini');

const NOTE = randomUUID();
const EVERYTHING = 'Kiểm tra lỗi, chỗ chưa rõ, câu hỏi ôn, biên bản, giao việc, nhắc hạn';
const reply = (calls, text = '') => ({
  content: { role: 'model', parts: calls.length ? calls.map((c) => ({ functionCall: c })) : [{ text }] },
  calls,
  text,
});
const json = (value) => reply([], JSON.stringify(value));
const delegate = (agent, objective = agent, wants = Object.keys(AGENTS[agent].wants)) => ({
  name: 'delegate',
  args: { agent, wants, objective, outputFormat: 'x', noteIds: [NOTE], boundaries: 'x' },
});
const quotaError = (retryAfter = 7) => new GeminiError('Hết hạn mức tạm thời', 429, { retryAfter });
const DONE = {
  'kiem-tra': { summary: 'Có một lỗi.', issues: [] },
  'hoc-tap': {
    summary: 'Có câu hỏi.',
    gaps: [],
    questions: [{ question: 'TCP?', answer: 'a', level: 'de' }],
  },
  'thu-ky': { summary: 'Có một việc.', decisions: [], actions: [] },
};

/** Chạy một run của điều phối viên với kho lưu trong bộ nhớ. script(agent, input, lượt của agent đó). */
async function runOpen(
  t,
  script,
  { patienceOptions, agent = 'dieu-phoi', request = EVERYTHING, skillPrompt } = {},
) {
  const seen = { steps: [], events: [], calls: [], sleeps: [] };
  const methods = {
    createRun: async (_, o) => ({ ...o, budget: { limit: o.budgetLimit } }),
    addStep: async (_, __, seq, step) => void seen.steps.push({ seq, ...step }),
    firstReadableNote: async () => NOTE,
    saveOutput: async (_, o) => void (seen.output = o.content),
    finishRun: async (_, __, r) => void (seen.finish = r),
  };
  for (const [name, fn] of Object.entries(methods)) t.mock.method(store, name, fn);
  const db = {
    query: async (sql) => {
      if (sql.includes('SELECT n.content')) return { rows: [{ content: 'AAA BBB CCC' }] };
      return { rows: [] };
    },
  };
  const turns = {};
  const gemini = {
    mock: true,
    async generateWithTools(input) {
      const names = input.tools.map((x) => x.name);
      const who = names.includes('delegate')
        ? 'dieu-phoi'
        : names.includes('propose_note_edit')
          ? 'kiem-tra'
          : names.includes('share_task')
            ? 'thu-ky'
            : 'hoc-tap';
      turns[who] = (turns[who] ?? 0) + 1;
      seen.calls.push(who);
      return script(who, input, turns[who]);
    },
  };
  const executor = createExecutor({
    db,
    gemini,
    patienceOptions: { sleep: async (ms) => void seen.sleeps.push(ms), ...patienceOptions },
  });
  const run = await executor.start('u', { agent, request, noteIds: [NOTE], skillPrompt });
  executor.subscribe(run.id, (e) => seen.events.push(e));
  await executor.idle();
  return seen;
}

test('lượt tổng hợp hỏng: phần agent con đã làm và đề xuất vẫn được lưu', async (t) => {
  const seen = await runOpen(t, (who, input, turn) => {
    if (who === 'dieu-phoi') {
      if (turn === 1) return reply([delegate('kiem-tra'), delegate('hoc-tap')]);
      throw new GeminiError('hỏng hẳn', 502);
    }
    if (who === 'kiem-tra' && turn === 1) {
      return reply([
        { name: 'propose_note_edit', args: { noteId: NOTE, find: 'AAA', replace: 'X', reason: 'sai' } },
      ]);
    }
    return json(DONE[who]);
  });
  assert.equal(seen.finish.status, 'incomplete');
  assert.ok(seen.finish.reason);
  assert.match(seen.output.answer, /Kiểm tra ghi chú.*Có một lỗi/);
  assert.match(seen.output.answer, /Ôn tập.*Có câu hỏi/);
  assert.deepEqual(
    seen.output.edits.map((e) => e.replace),
    ['X'],
  );
  assert.deepEqual(seen.output.unfinished, []);
  assert.equal(seen.output.parts.length, 2);
});

test('không có gì để giữ thì run vẫn báo thất bại', async (t) => {
  const seen = await runOpen(t, () => {
    throw new GeminiError('hỏng hẳn', 502);
  });
  assert.equal(seen.finish.status, 'failed');
  assert.equal(seen.output, undefined);
});

test('chạm hạn mức: chờ đúng thời gian Gemini báo, báo cho app rồi làm tiếp', async (t) => {
  let blocked = 1;
  const seen = await runOpen(t, (who, input, turn) => {
    if (who === 'dieu-phoi' && turn === 1) return reply([delegate('kiem-tra')]);
    if (who === 'kiem-tra' && blocked-- > 0) throw quotaError(7);
    return who === 'dieu-phoi' ? json({ answer: 'Xong.' }) : json(DONE[who]);
  });
  assert.equal(seen.finish.status, 'done');
  assert.equal(seen.output.answer, 'Xong.');
  assert.equal(seen.sleeps.length, 1);
  assert.ok(seen.sleeps[0] >= 7000 && seen.sleeps[0] < 7500);
  assert.deepEqual(
    seen.events.filter((e) => e.type === 'wait').map((e) => e.wait),
    [{ agent: 'kiem-tra', seconds: 7, reason: 'quota' }],
  );
});

test('chờ có giới hạn: hạn mức quá xa thì dừng, không treo', async (t) => {
  const seen = await runOpen(
    t,
    () => {
      throw quotaError(90);
    },
    { patienceOptions: { maxWaitMs: 60_000 } },
  );
  assert.equal(seen.finish.status, 'failed');
  assert.equal(seen.finish.reason, 'GEMINI_QUOTA');
  assert.deepEqual(seen.sleeps, []);
});

test('lỗi tạm thời được gọi lại tối đa hai lần, lỗi dữ liệu thì không', async () => {
  const run = async (error, failures) => {
    const waits = [];
    let calls = 0;
    const gemini = {
      async generateWithTools() {
        if (calls++ < failures) throw error;
        return json(DONE['hoc-tap']);
      },
    };
    const result = await runAgent({
      gemini,
      def: AGENTS['hoc-tap'],
      brief: { objective: 'x' },
      ctx: { db: null, uid: 'u' },
      budget: createBudget(4),
      onWait: (w) => waits.push(w.reason),
      patience: createPatience({ sleep: async () => {} }),
    }).catch((err) => err);
    return { result, calls, waits };
  };
  const busy = new GeminiError('quá tải', 502, { transient: true });
  const ok = await run(busy, 2);
  assert.equal(ok.result.status, 'done');
  assert.deepEqual(ok.waits, ['busy', 'busy']);
  assert.equal((await run(busy, 9)).calls, 3);
  assert.equal((await run(new GeminiError('sai dữ liệu', 502), 9)).calls, 1);
});

test('gemini: mất kết nối và quá tải là lỗi tạm thời, dữ liệu sai thì không', async (t) => {
  const ask = async (respond) => {
    t.mock.method(global, 'fetch', respond);
    const gemini = createGemini({ apiKey: 'k', model: 'a', fallback: 'b', limits: { a: 9, b: 9 } });
    return gemini.generateWithTools({ system: 's', contents: [], tools: [] }).catch((err) => err);
  };
  assert.equal((await ask(async () => Promise.reject(Error('ECONNRESET')))).transient, true);
  assert.equal((await ask(async () => Response.json({}, { status: 503 }))).transient, true);
  assert.equal((await ask(async () => Response.json({}, { status: 400 }))).transient, false);
});

test('ba agent con cùng chạy dài vẫn đủ lượt để tổng hợp', async (t) => {
  const seen = await runOpen(t, (who, input, turn) => {
    if (who === 'dieu-phoi') {
      return turn === 1
        ? reply([delegate('kiem-tra'), delegate('hoc-tap'), delegate('thu-ky')])
        : json({ answer: 'Đủ cả ba.' });
    }
    // Dùng hết lượt được phép: chỉ trả lời khi bị buộc ở lượt cuối.
    return input.final ? json(DONE[who]) : reply([{ name: 'read_notes', args: { noteIds: [NOTE] } }]);
  });
  assert.equal(seen.finish.status, 'done');
  assert.equal(seen.output.answer, 'Đủ cả ba.');
  assert.deepEqual(
    seen.output.parts.map((p) => p.status),
    ['done', 'done', 'done'],
  );
  assert.ok(seen.finish.budgetUsed <= AGENTS['dieu-phoi'].budget);
});

test('ngân sách agent con: có trần riêng và luôn chừa lượt cho điều phối viên', () => {
  const parent = createBudget(5);
  const [a, b] = [childBudget(parent, 2), childBudget(parent, 4)];
  assert.deepEqual([a.take(), a.take(), a.take()], [true, true, false]);
  assert.deepEqual([b.take(), b.take(), b.take()], [true, true, false]);
  assert.equal(parent.left(), 1);
});

test('nhiều việc của thư ký không chặn đề xuất sửa của kiểm tra', async () => {
  const proposals = Array.from({ length: 10 }, (_, i) => ({ id: String(i + 1), type: 'task', noteId: NOTE }));
  const db = { query: async () => ({ rows: [{ content: 'AAA' }] }) };
  const res = await tools.execute(
    { name: 'propose_note_edit', args: { noteId: NOTE, find: 'AAA', replace: 'B', reason: 'sai' } },
    ['propose_note_edit'],
    { db, uid: 'u', proposals },
  );
  assert.equal(res.response.proposed, true);
  assert.equal(proposals.at(-1).id, '11');
});

test('bước tiến độ nói đúng: công cụ báo lỗi hoặc agent con hỏng thì ok = false', async (t) => {
  const seen = await runOpen(t, (who, input, turn) => {
    if (who === 'dieu-phoi') {
      return turn === 1 ? reply([delegate('kiem-tra'), delegate('hoc-tap')]) : json({ answer: 'x' });
    }
    if (who === 'hoc-tap') throw new GeminiError('hỏng', 502);
    if (turn === 1) {
      return reply([
        {
          name: 'propose_note_edit',
          args: { noteId: NOTE, find: 'không có', replace: 'X', reason: 'sai' },
        },
      ]);
    }
    return json(DONE[who]);
  });
  assert.equal(seen.steps.find((s) => s.tool === 'propose_note_edit').ok, false);
  const byTarget = Object.fromEntries(
    seen.steps.filter((s) => s.tool === 'delegate').map((s) => [s.target, [s.ok, s.status]]),
  );
  assert.deepEqual(byTarget, { 'kiem-tra': [true, 'done'], 'hoc-tap': [false, 'failed'] });
  assert.deepEqual(
    seen.steps.find((s) => s.targets),
    { ...seen.steps.find((s) => s.targets), targets: ['kiem-tra', 'hoc-tap'] },
  );
});

test('kết quả dài hơn giới hạn thì cắt bớt, không bỏ cả kết quả', () => {
  const q = { question: 'q', answer: 'a', level: 'de' };
  const study = AGENTS['hoc-tap'].output.parse({
    summary: 's'.repeat(3000),
    gaps: [],
    questions: Array(30).fill(q),
  });
  assert.equal(study.questions.length, 20);
  assert.equal(study.summary.length, 1000);
  assert.equal(AGENTS['dieu-phoi'].output.parse({ answer: 'a'.repeat(9000) }).answer.length, 3000);
  assert.equal(AGENTS['hoc-tap'].output.safeParse({ summary: 1 }).success, false);
});

test('trả lời sai dạng JSON: xin viết lại một lần', async () => {
  const seen = [];
  const turns = [reply([], 'Đây là câu hỏi ôn.'), json(DONE['hoc-tap'])];
  const result = await runAgent({
    gemini: { generateWithTools: async (input) => (seen.push(input), turns.shift()) },
    def: AGENTS['hoc-tap'],
    brief: { objective: 'x' },
    ctx: { db: null, uid: 'u' },
    budget: createBudget(4),
  });
  assert.equal(result.output.questions.length, 1);
  assert.equal(seen.length, 2);
  assert.equal(seen[1].final, true);
});

test('điều phối viên trả lời bằng chữ thường: vẫn dùng được khi đã có phần của agent con', async (t) => {
  const seen = await runOpen(t, (who, input, turn) => {
    if (who !== 'dieu-phoi') return json(DONE[who]);
    return turn === 1 ? reply([delegate('kiem-tra')]) : reply([], 'Ghi chú có một chỗ sai.');
  });
  assert.equal(seen.finish.status, 'incomplete');
  assert.equal(seen.output.answer, 'Ghi chú có một chỗ sai.');
});

test('agent con nhận yêu cầu gốc để giữ đúng số lượng người dùng nói', async (t) => {
  let brief;
  await runOpen(t, (who, input, turn) => {
    if (who === 'dieu-phoi') return turn === 1 ? reply([delegate('hoc-tap')]) : json({ answer: 'x' });
    brief = input.contents[0].parts[0].text;
    return json(DONE[who]);
  });
  assert.match(brief, /Yêu cầu gốc.*Kiểm tra lỗi/);
});

test('id ghi chú bị chép sai một ký tự được hiểu đúng, id lạ thì không', async () => {
  const asked = [];
  const db = { query: async (_, params) => (asked.push(params[1]), { rows: [] }) };
  const ctx = { db, uid: 'u', knownIds: new Map([[NOTE, 'Mạng']]) };
  const typo = NOTE.slice(0, -1) + (NOTE.endsWith('0') ? '1' : '0');
  const stranger = randomUUID();
  const res = await tools.execute(
    { name: 'read_notes', args: { noteIds: [typo, stranger] } },
    ['read_notes'],
    ctx,
  );
  assert.equal(res.ok, true);
  assert.deepEqual(asked[0], [NOTE, stranger]);
});

test('mã ghi chú không lọt vào câu chữ, trường noteId giữ nguyên', () => {
  const ctx = { knownIds: new Map([[NOTE, 'Mạng máy tính']]) };
  const other = randomUUID();
  assert.deepEqual(
    tools.hideIds(ctx, {
      detail: `Ghi chú 'Mạng' (${NOTE}) lệch với ghi chú ${NOTE.slice(0, 8)}, xem ${other}. Hạn 20261230.`,
      noteId: NOTE,
      noteIds: [NOTE],
    }),
    {
      detail: `Ghi chú 'Mạng' lệch với ghi chú "Mạng máy tính", xem ghi chú. Hạn 20261230.`,
      noteId: NOTE,
      noteIds: [NOTE],
    },
  );
  assert.equal(tools.hideIds(ctx, null), null);
});

test('kiểm tra báo lỗi mà quên soạn đề xuất: nhắc một lần, giữ kết quả đã có', async () => {
  const issue = { kind: 'sai', detail: 'AAA phải là B', noteIds: [NOTE] };
  const found = json({ summary: 'Có lỗi.', issues: [issue] });
  const edit = {
    name: 'propose_note_edit',
    args: { noteId: NOTE, find: 'AAA', replace: 'B', reason: 'sai' },
  };
  const run = async (turns) => {
    const proposals = [];
    let calls = 0;
    const result = await runAgent({
      gemini: {
        generateWithTools: async () => {
          calls++;
          const next = turns.shift();
          if (next instanceof Error) throw next;
          return next;
        },
      },
      def: AGENTS['kiem-tra'],
      brief: { objective: 'x' },
      ctx: { db: { query: async () => ({ rows: [{ content: 'AAA' }] }) }, uid: 'u', proposals },
      budget: createBudget(6),
    });
    return { result, proposals, calls };
  };
  const fixed = await run([found, reply([edit])]);
  assert.equal(fixed.proposals.length, 1);
  assert.equal(fixed.result.output.summary, 'Có lỗi.');
  assert.equal(fixed.calls, 2); // không tốn thêm lượt chỉ để viết lại kết quả
  // Đã có đề xuất, hoặc chỉ là mâu thuẫn không rõ bên nào đúng: không nhắc.
  assert.equal((await run([reply([edit]), found])).calls, 2);
  assert.equal((await run([json({ summary: 's', issues: [{ ...issue, kind: 'mau_thuan' }] })])).calls, 1);
  // Mâu thuẫn mà kiến thức chung đã biết bên nào đúng: phải có đề xuất như lỗi sai.
  const known = json({ summary: 's', issues: [{ ...issue, kind: 'mau_thuan', known: true }] });
  assert.equal((await run([known, reply([edit])])).proposals.length, 1);
  // Lượt nhắc hỏng thì vẫn giữ kết quả đã có.
  const broken = await run([found, new GeminiError('hỏng', 502)]);
  assert.equal(broken.result.status, 'done');
  assert.equal(broken.result.output.issues.length, 1);
});

test('chỉ giao đúng phần người dùng xin: phần thừa model vẫn làm thì bị bỏ', async (t) => {
  let studyBrief;
  const seen = await runOpen(t, (who, input, turn) => {
    if (who === 'dieu-phoi')
      return turn === 1
        ? reply([delegate('hoc-tap', 'tìm chỗ chưa rõ', ['cho_chua_ro'])])
        : json({ answer: 'x', unfinished: [] });
    studyBrief = input.contents[0].parts[0].text;
    return json({ ...DONE['hoc-tap'], gaps: [{ topic: 'LSA', reason: 'r' }] });
  });
  const [part] = seen.output.parts;
  assert.deepEqual(part.output.questions, []); // không ai xin câu hỏi ôn
  assert.equal(part.output.gaps.length, 1);
  assert.match(studyBrief, /CHỈ cần: chỗ ghi chú còn thiếu.*KHÔNG làm: câu hỏi ôn/);
});

test('chỉ xin lời nhắc: agent thư ký không có công cụ giao việc, không trả biên bản', () => {
  const { def, trim } = narrow(AGENTS['thu-ky'], ['loi_nhac']);
  assert.ok(def.tools.includes('create_reminder') && !def.tools.includes('share_task'));
  const output = { summary: 's', decisions: ['d'], actions: [{ task: 'x' }] };
  assert.deepEqual(trim(output), { summary: 's', decisions: [], actions: [] });
  assert.equal(trim(null), null);
  // Trường dùng chung cho hai phần thì còn giữ khi một phần được chọn.
  assert.equal(narrow(AGENTS['thu-ky'], ['giao_viec']).trim(output).actions.length, 1);
  assert.ok(AGENTS['thu-ky'].tools.includes('share_task')); // định nghĩa gốc không bị sửa
});

test('giao việc mà không nói cần phần nào thì phải nói lại, không tự đoán', async (t) => {
  const seen = await runOpen(t, (who, input, turn) => {
    if (who === 'hoc-tap') return json(DONE['hoc-tap']);
    if (turn === 1) return reply([delegate('hoc-tap', 'ôn', [])]);
    if (turn === 2) {
      assert.match(input.contents.at(-1).parts[0].functionResponse.response.error, /cau_hoi_on, cho_chua_ro/);
      return reply([delegate('hoc-tap', 'ôn', ['cau_hoi_on'])]);
    }
    return json({ answer: 'x', unfinished: [] });
  });
  assert.equal(seen.output.parts.length, 1);
  assert.equal(seen.output.parts[0].output.questions.length, 1);
});

test('câu hỏi thông tin: điều phối viên tự trả lời, chỉ một lượt gọi, không kèm gì thêm', async (t) => {
  const seen = await runOpen(t, () => json({ answer: 'Hạn là 08/01.', unfinished: ['x'] }));
  assert.equal(seen.finish.status, 'done');
  assert.deepEqual(seen.calls, ['dieu-phoi']);
  assert.equal(seen.output.answer, 'Hạn là 08/01.');
  assert.deepEqual(
    [seen.output.parts, seen.output.edits, seen.output.tasks, seen.output.reminders, seen.output.unfinished],
    [[], [], [], [], []],
  );
});

test('điều phối viên chỉ nhận kết luận và số lượng, không thấy đáp án để chép lại', async (t) => {
  let back;
  const seen = await runOpen(t, (who, input, turn) => {
    if (who === 'hoc-tap')
      return json({
        ...DONE['hoc-tap'],
        questions: [{ question: 'TCP?', answer: 'ĐÁP ÁN BÍ MẬT', level: 'de' }],
      });
    if (turn === 1) return reply([delegate('hoc-tap', 'câu hỏi', ['cau_hoi_on'])]);
    back = input.contents.at(-1).parts[0].functionResponse.response;
    return json({ answer: 'x', unfinished: [] });
  });
  assert.deepEqual(back.result, { summary: 'Có câu hỏi.', shownBelow: ['1 câu hỏi ôn kèm đáp án'] });
  assert.ok(!JSON.stringify(back).includes('BÍ MẬT'));
  assert.equal(seen.output.parts[0].output.questions[0].answer, 'ĐÁP ÁN BÍ MẬT'); // app vẫn nhận đủ
});

test('nhờ giao việc mà không soạn được đề xuất nào: báo rõ để không nói là đã giao', async (t) => {
  let back;
  await runOpen(t, (who, input, turn) => {
    if (who !== 'dieu-phoi') return json(DONE['thu-ky']);
    if (turn === 1) return reply([delegate('thu-ky', 'giao việc', ['giao_viec'])]);
    back = input.contents.at(-1).parts[0].functionResponse.response;
    return json({ answer: 'x', unfinished: [] });
  });
  assert.deepEqual(back.proposals, []);
  assert.match(back.note, /KHÔNG soạn được đề xuất nào/);
});

test('hứa có phần bên dưới mà chưa giao việc: phải giao thật rồi viết lại câu trả lời', async (t) => {
  const promise = json({ answer: 'Có lỗi, mình soạn sẵn bản sửa bên dưới.', unfinished: [] });
  const seen = await runOpen(t, (who, input, turn) => {
    if (who === 'kiem-tra') return json(DONE['kiem-tra']);
    if (turn === 1) return promise;
    if (turn === 2) {
      assert.match(input.contents.at(-1).parts[0].text, /KHÔNG có gì/);
      assert.equal(input.force, 'delegate'); // người dùng có nhờ thật nên buộc giao, không chỉ nhắc
      return reply([delegate('kiem-tra', 'tìm lỗi')]);
    }
    assert.equal(input.force, undefined);
    return json({ answer: 'Có một lỗi.', unfinished: [] });
  });
  assert.equal(seen.output.answer, 'Có một lỗi.');
  assert.equal(seen.output.parts.length, 1);
  // Chỉ nhắc một lần: model vẫn trả lời như cũ thì dừng, không lặp vô hạn.
  const stubborn = await runOpen(t, () => promise);
  assert.equal(stubborn.finish.status, 'done');
  assert.equal(stubborn.calls.length, 2);
  // Vẫn hứa suông thì server bỏ câu đó, người dùng không phải tìm thứ không có.
  assert.match(stubborn.output.answer, /chưa soạn được/);
  const half = await runOpen(t, () =>
    json({ answer: 'Lan làm slide. Đã soạn sẵn việc giao, bạn duyệt bên dưới nhé.', unfinished: [] }),
  );
  assert.match(half.output.answer, /^Lan làm slide\.\n\nMình chưa soạn được/);
  // Lời dẫn vào danh sách nằm ngay trong câu trả lời thì không phải lời hứa.
  const list = await runOpen(t, () => json({ answer: 'Các bài học bên dưới:\n- Mạng', unfinished: [] }), {
    request: 'các bài học tôi đã học',
  });
  assert.equal(list.calls.length, 1);
  // Đã có kết quả bên dưới thì câu đó đúng, không nhắc.
  const found = { ...DONE['kiem-tra'], issues: [{ kind: 'mau_thuan', detail: 'd', noteIds: [NOTE] }] };
  const honest = await runOpen(t, (who, input, turn) => {
    if (who === 'kiem-tra') return json(found);
    return turn === 1 ? reply([delegate('kiem-tra', 'tìm lỗi')]) : promise;
  });
  assert.equal(honest.calls.filter((c) => c === 'dieu-phoi').length, 2);
});

test('dùng @Skill: phải viết trọn văn bản trong câu trả lời, không hứa suông', async (t) => {
  const promise = json({ answer: 'Đã soạn sẵn biên bản cuộc họp bên dưới.', unfinished: [] });
  const options = { request: 'Họp tuần 5', skillPrompt: 'Chốt biên bản. Yêu cầu thêm: {{input}}' };
  const seen = await runOpen(
    t,
    (who, input, turn) => {
      if (turn === 1) {
        const brief = JSON.stringify(input.contents);
        assert.match(brief, /Yêu cầu thêm: Họp tuần 5/);
        assert.doesNotMatch(brief, /{{input}}/);
        return promise;
      }
      assert.match(input.contents.at(-1).parts[0].text, /TRỌN văn bản/);
      assert.equal(input.force, undefined);
      return json({ answer: '## Quyết định đã chốt\n- Nộp ngày 30/12', unfinished: [] });
    },
    options,
  );
  assert.match(seen.output.answer, /Nộp ngày 30\/12/);
  // Model vẫn hứa suông thì nói thật là chưa soạn được.
  const stubborn = await runOpen(t, () => promise, options);
  assert.match(stubborn.output.answer, /^Mình chưa soạn được/);
});

test('nói không có chỗ sai mà chưa kiểm tra: buộc giao cho agent kiểm tra', async (t) => {
  const clear = json({ answer: 'Các ghi chú của bạn không có chỗ nào sai hoặc mâu thuẫn.', unfinished: [] });
  const request = 'Ghi chú của tôi có chỗ nào sai hoặc mâu thuẫn không?';
  const seen = await runOpen(
    t,
    (who, input, turn) => {
      if (who === 'kiem-tra') return json(DONE['kiem-tra']);
      if (turn === 1) return clear;
      if (turn === 2) {
        assert.equal(input.force, 'delegate');
        return reply([delegate('kiem-tra', 'tìm lỗi')]);
      }
      // Agent kiểm tra không soạn bản sửa thì điều phối viên phải biết để không nói là có.
      assert.match(JSON.stringify(input.contents.at(-1)), /KHÔNG nói đã soạn bản sửa/);
      return clear; // đã kiểm tra thật thì được nói là không có
    },
    { request },
  );
  assert.equal(seen.output.parts.length, 1);
  assert.match(seen.output.answer, /không có chỗ nào sai/);
  // Không hỏi về lỗi thì câu "không có" chỉ là câu trả lời thông tin, không giao thêm việc.
  const info = await runOpen(
    t,
    () => json({ answer: 'Không có ghi chú nào nói về lỗi mạng.', unfinished: [] }),
    {
      request: 'Tôi có ghi gì về mạng?',
    },
  );
  assert.equal(info.calls.length, 1);
});

test('Gemini trả lời rỗng thì gọi lại, bị chặn nội dung thì không', async () => {
  const input = { system: 's', contents: [], tools: [] };
  const fail = async (t, body) => {
    const mock = t.mock.method(globalThis, 'fetch', async () => new Response(JSON.stringify(body)));
    const error = await createGemini({ apiKey: 'k' })
      .generateWithTools(input)
      .then(
        () => null,
        (e) => e,
      );
    mock.mock.restore();
    return error;
  };
  const t = test;
  const empty = await fail(t, { candidates: [{ finishReason: 'STOP', content: { parts: [] } }] });
  assert.equal(empty.transient, true);
  const blocked = await fail(t, { promptFeedback: { blockReason: 'SAFETY' } });
  assert.equal(blocked.transient, false);
});

test('chỉ hỏi thông tin mà model đòi giao việc: chặn, để tự trả lời', async (t) => {
  let back;
  const seen = await runOpen(
    t,
    (who, input, turn) => {
      if (turn === 1) return reply([delegate('hoc-tap', 'chỗ chưa rõ', ['cho_chua_ro'])]);
      back = input.contents.at(-1).parts[0].functionResponse.response;
      return json({ answer: 'Mạng máy tính và Giải tích 2.', unfinished: [] });
    },
    { request: 'các bài học tôi đã học' },
  );
  assert.equal(back.status, 'refused');
  assert.match(back.error, /TỰ TRẢ LỜI/);
  assert.deepEqual(seen.calls, ['dieu-phoi', 'dieu-phoi']);
  assert.deepEqual(seen.output.parts, []);
  // Người dùng nói khác các từ đã liệt kê: model gọi lại lần nữa thì vẫn được làm.
  const again = await runOpen(
    t,
    (who, input, turn) => {
      if (who === 'hoc-tap') return json(DONE['hoc-tap']);
      if (turn <= 2) return reply([delegate('hoc-tap', 'x', ['cau_hoi_on'])]);
      return json({ answer: 'x', unfinished: [] });
    },
    { request: 'thử tài tôi chương 3 xem' },
  );
  assert.equal(again.output.parts.length, 1);
});

test('từ ngữ xin việc: nhận ra lời nhờ thật, không nhầm với câu hỏi thường', () => {
  const plain = (s) => s.normalize('NFD').replace(/\p{M}/gu, '').replace(/đ/gi, 'd').toLowerCase();
  const wanted = (request) =>
    ['hoc-tap', 'kiem-tra', 'thu-ky'].flatMap((agent) =>
      Object.entries(AGENTS[agent].wants)
        .filter(([, part]) => part.asks.test(plain(request)))
        .map(([key]) => key),
    );
  for (const [request, keys] of [
    ['Tạo 5 câu hỏi ôn về TCP', ['cau_hoi_on']],
    ['cho minh vai cau quiz chuong 3', ['cau_hoi_on']],
    ['Phần nào tôi còn chưa hiểu?', ['cho_chua_ro']],
    ['Ghi chú của tôi có chỗ nào sai hoặc mâu thuẫn không?', ['tim_loi']],
    ['Nhắc tôi hạn nộp báo cáo mạng', ['loi_nhac']],
    ['Giao việc trong biên bản họp cho mọi người', ['bien_ban', 'giao_viec']],
    ['các bài học tôi đã học', []],
    ['OSPF dùng thuật toán gì?', []],
    ['Giới thiệu giao thức OSPF', []],
    ['Tóm tắt ghi chú OSPF giúp tôi', []],
  ])
    assert.deepEqual(wanted(request), keys, request);
});

test('model trả lời rỗng: lần gọi lại có lời nhắc, lịch sử chính không bị thêm', async (t) => {
  const inputs = [];
  const seen = await runOpen(t, (who, input) => {
    inputs.push(input.contents.length);
    if (inputs.length === 1) throw new GeminiError('rỗng', 502, { transient: true, empty: true });
    assert.match(input.contents.at(-1).parts[0].text, /trả lời rỗng/);
    return json({ answer: 'xong', unfinished: [] });
  });
  assert.equal(seen.finish.status, 'done');
  assert.deepEqual(inputs, [1, 2]);
});

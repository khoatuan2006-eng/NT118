const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const store = require('../../src/services/agents.service');
const { createExecutor } = require('../../src/agents/executor');

for (const failSecond of [false, true]) {
  test('parallel delegation isolates proposals, second failure=' + failSecond, async (t) => {
    let saved, responses, status;
    const methods = {
      createRun: async (_, o) => ({ ...o, budget: { limit: 10 } }),
      addStep: async () => {},
      firstReadableNote: async () => null,
      saveOutput: async (_, o) => {
        saved = o.content;
      },
      finishRun: async (_, id, r) => {
        status = r.status;
      },
    };
    for (const [name, fn] of Object.entries(methods)) t.mock.method(store, name, fn);
    const noteId = randomUUID();
    const db = {
      query: async (sql) => ({ rows: sql.includes('SELECT n.content') ? [{ content: 'AAA BBB' }] : [] }),
    };
    const reply = (calls, text = '') => ({ content: { role: 'model', parts: [{ text }] }, calls, text });
    const gemini = {
      mock: true,
      async generateWithTools({ contents }) {
        const prompt = contents[0].parts[0].text;
        const main = prompt.startsWith('Mục tiêu: MAIN'); // brief của agent con cũng mang yêu cầu gốc
        const a = prompt.includes('AAA') ? 'AAA' : 'BBB';
        if (contents.length === 1) {
          if (main)
            return reply(
              ['AAA', 'BBB'].map((item) => ({
                name: 'delegate',
                args: {
                  agent: 'kiem-tra',
                  objective: 'check ' + item,
                  outputFormat: 'JSON',
                  noteIds: [noteId],
                  boundaries: 'single',
                },
              })),
            );
          return reply([{ name: 'propose_note_edit', args: { noteId, find: a, replace: 'CCC', reason: a } }]);
        }
        if (main) {
          responses = contents.at(-1).parts.map((p) => p.functionResponse.response);
          return reply([], '{"answer":"ok"}');
        }
        if (a === 'BBB' && failSecond) throw Error('second failed');
        return reply([], '{"summary":"ok","issues":[]}');
      },
    };
    const e = createExecutor({ db, gemini });
    await e.start('test', {
      agent: 'dieu-phoi',
      request: 'MAIN Kiểm tra lỗi, chỗ chưa rõ, câu hỏi ôn, biên bản, giao việc, nhắc hạn',
      noteIds: [noteId],
    });
    await e.idle();
    assert.equal(status, 'done');
    assert.deepEqual(responses[0].proposals, ['edit: AAA']);
    assert.deepEqual(responses[1].proposals, failSecond ? undefined : ['edit: BBB']);
    assert.deepEqual(saved.edits.map((e) => e.reason).sort(), failSecond ? ['AAA'] : ['AAA', 'BBB']);
    assert.equal(new Set(saved.edits.map((e) => e.id)).size, saved.edits.length);
  });
}

test('approval only accepts known IDs, retry must match the original selection', async () => {
  const content = { tasks: [{ id: '1' }, { id: '2' }] };
  const db = {
    query: async (sql) => {
      if (sql.startsWith('UPDATE')) return { rowCount: 0 };
      return { rowCount: 1, rows: [{ content, status: 'accepted', approved_ids: ['1', '2'] }] };
    },
  };
  const accept = (ids) => store.decideOutput(db, 'owner', 'result', 'accepted', ids);
  assert.equal((await accept(['2', '1'])).status, 'accepted');
  await assert.rejects(accept(['1']), { code: 'OUTPUT_DECIDED' });
  await assert.rejects(accept(['1', '1']), { code: 'INVALID_APPROVAL' });
  await assert.rejects(accept(['3']), { code: 'INVALID_APPROVAL' });
});

test('study delegate exposes only writable, attributable questions for approval', async (t) => {
  const id = randomUUID();
  let saved;
  const methods = {
    createRun: async (_, o) => ({ ...o, budget: { limit: 10 } }),
    addStep: async () => {},
    firstReadableNote: async () => id,
    saveOutput: async (_, o) => {
      saved = o.content;
    },
    finishRun: async () => {},
  };
  for (const [name, fn] of Object.entries(methods)) t.mock.method(store, name, fn);
  const db = { query: async (sql) => ({ rows: sql.includes('SELECT n.id FROM notes') ? [{ id }] : [] }) };
  const reply = (calls, text = '') => ({ content: { role: 'model', parts: [{ text }] }, calls, text });
  const gemini = {
    mock: true,
    async generateWithTools({ contents }) {
      if (contents[0].parts[0].text.startsWith('Mục tiêu: MAIN')) {
        if (contents.length > 1) return reply([], '{"answer":"ok"}');
        return reply([
          {
            name: 'delegate',
            args: {
              agent: 'hoc-tap',
              wants: ['cau_hoi_on'],
              objective: 'make quiz',
              outputFormat: 'JSON',
              noteIds: [id],
              boundaries: 'single',
            },
          },
        ]);
      }
      const q = { question: 'TCP?', answer: 'a', level: 'de' };
      return reply(
        [],
        JSON.stringify({ summary: 'ok', gaps: [], questions: [q, { ...q, noteId: randomUUID() }] }),
      );
    },
  };
  const e = createExecutor({ db, gemini });
  await e.start('test', {
    agent: 'dieu-phoi',
    request: 'MAIN Kiểm tra lỗi, chỗ chưa rõ, câu hỏi ôn, biên bản, giao việc, nhắc hạn',
    noteIds: [id],
  });
  await e.idle();
  const [first, other] = saved.parts[0].output.questions;
  assert.equal(first.noteId, id);
  assert.equal(first.approvalId, 'q1');
  assert.equal(other.noteId, null);
  assert.equal(other.approvalId, undefined);
});

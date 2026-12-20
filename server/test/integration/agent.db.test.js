const test = require('node:test');
const assert = require('node:assert/strict');
const { setupDbApp } = require('../helpers/db-app');
const { runAgent } = require('../../src/services/agent.service');

const DB_URL = process.env.DATABASE_URL;

/** Gemini giả: trả lần lượt các lượt đã soạn sẵn và ghi lại yêu cầu để kiểm tra. */
function scriptedGemini(turns) {
  const requests = [];
  return {
    mock: false,
    model: 'fake-model',
    requests,
    async generateContent(request) {
      requests.push(structuredClone(request));
      const next = turns.shift();
      if (!next) throw Object.assign(new Error('hết kịch bản'), { code: 'SCRIPT_END' });
      return { parts: typeof next === 'function' ? next(request) : next, model: 'fake-model' };
    },
  };
}

const call = (name, args) => ({ functionCall: { name, args } });

test(
  'Agent: gọi công cụ thật trên DB, đề xuất Diff và lịch nhắc, không tự sửa dữ liệu',
  { skip: !DB_URL },
  async (t) => {
    const { call: http, login, people, pool } = await setupDbApp(t, ['a', 'b']);
    const a = (await login('a')).accessToken;
    const b = (await login('b')).accessToken;
    const uid = people.a.uid;

    const old = await http('/api/v1/notes', {
      token: a,
      body: {
        title: 'Tích phân đường',
        content: 'Định lý Green: $$\\oint P\\,dx + Q\\,dy$$\nCông thức cũ sai dấu',
      },
    });
    const other = await http('/api/v1/notes', {
      token: b,
      body: { title: 'Của B', content: 'Tích phân đường bí mật' },
    });
    const noteId = old.data.id;

    const gemini = scriptedGemini([
      [
        call('search_notes', { query: 'tích phân đường', limit: 5 }),
        call('read_note', { noteId: other.data.id }),
      ],
      (request) => {
        // Kết quả công cụ được gửi lại cho model dưới dạng functionResponse.
        const responses = request.contents.at(-1).parts.map((p) => p.functionResponse);
        assert.equal(responses[0].name, 'search_notes');
        assert.ok(responses[0].response.results.some((r) => r.id === noteId));
        assert.ok(
          !responses[0].response.results.some((r) => r.id === other.data.id),
          'không thấy ghi chú người khác',
        );
        assert.ok(responses[1].response.error, 'không đọc được ghi chú của người khác');
        return [
          call('propose_note_edit', {
            noteId,
            newContent: 'Định lý Green: $$\\oint P\\,dx + Q\\,dy$$\nĐã sửa dấu',
            summary: 'Sửa dấu',
          }),
          call('propose_reminder', {
            noteId,
            remindAt: new Date(Date.now() + 86_400_000).toISOString(),
            reason: 'Ôn',
          }),
          call('xoa_het_du_lieu', {}),
        ];
      },
      [{ text: 'Mình đã đề xuất sửa dấu và đặt lịch ôn ngày mai.' }],
    ]);

    const result = await runAgent({
      db: pool,
      gemini,
      uid,
      input: { message: 'Soát ghi chú tích phân đường', history: [] },
    });
    assert.equal(result.reply, 'Mình đã đề xuất sửa dấu và đặt lịch ôn ngày mai.');
    assert.deepEqual(
      result.steps.map((s) => [s.tool, s.ok]),
      [
        ['search_notes', true],
        ['read_note', false],
        ['propose_note_edit', true],
        ['propose_reminder', true],
        ['xoa_het_du_lieu', false],
      ],
    );
    const [edit, reminder] = result.proposals;
    assert.equal(edit.type, 'note_edit');
    assert.equal(edit.baseVersion, old.data.version);
    assert.match(edit.diff, /^-Công thức cũ sai dấu$/m);
    assert.match(edit.diff, /^\+Đã sửa dấu$/m);
    assert.equal(reminder.type, 'reminder');
    // Agent chỉ đề xuất: ghi chú trên máy chủ giữ nguyên.
    const still = await http(`/api/v1/notes/${noteId}`, { token: a });
    assert.equal(still.data.content, old.data.content);
    // Lượt cuối bị ép trả lời bằng chữ khi hết số bước.
    assert.equal(gemini.requests.length, 3);
    assert.ok(gemini.requests[0].tools[0].functionDeclarations.length >= 5);

    // Hết số bước cho phép: lượt cuối gửi toolConfig mode NONE.
    const limited = scriptedGemini([[call('search_notes', { query: 'x' })], [{ text: 'Xong.' }]]);
    const short = await runAgent({
      db: pool,
      gemini: limited,
      uid,
      maxSteps: 1,
      input: { message: 'x', history: [] },
    });
    assert.equal(short.reply, 'Xong.');
    assert.equal(limited.requests[1].toolConfig.functionCallingConfig.mode, 'NONE');

    // Model lỗi giữa chừng: trả kết quả dở dang, không ném lỗi.
    const broken = scriptedGemini([[call('search_notes', { query: 'x' })]]);
    const partial = await runAgent({ db: pool, gemini: broken, uid, input: { message: 'x', history: [] } });
    assert.equal(partial.interrupted.code, 'SCRIPT_END');
    assert.equal(partial.steps.length, 1);

    // Ghi chú đang mở trên máy (chưa đồng bộ) được ưu tiên hơn bản trên máy chủ.
    const local = scriptedGemini([
      [call('read_note', { noteId })],
      (request) => {
        const read = request.contents.at(-1).parts[0].functionResponse.response;
        assert.equal(read.content, 'Bản trên máy mới hơn');
        return [{ text: 'ok' }];
      },
    ]);
    await runAgent({
      db: pool,
      gemini: local,
      uid,
      input: {
        message: 'đọc',
        history: [],
        note: { id: noteId, title: 'Tích phân đường', content: 'Bản trên máy mới hơn' },
      },
    });
  },
);

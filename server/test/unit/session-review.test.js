const test = require('node:test');
const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { review, renderReview, validSources } = require('../../src/services/session-review');
const tools = require('../../src/agents/tools');

test('Chỉ công bố lựa chọn hợp lệ, cho phép ghi nhận chưa xác định', () => {
  const ids = [randomUUID(), randomUUID(), randomUUID()];
  const options = [
    { text: 'Ngày 15', sourceIds: ids.slice(0, 2) },
    { text: 'Ngày 16', sourceIds: ids.slice(2) },
  ];
  const input = (choice, custom) => [{ topic: 'Hạn', options, choice, custom }];
  for (const invalid of [input(-3), input(2), input(-2, ' ')])
    assert.equal(review.safeParse(invalid).success, false);
  const fixed = review.parse(input(-2, 'Ngày 17'));
  assert.equal(renderReview(fixed), '### Hạn\n\nNgày 17');
  assert.equal(renderReview(review.parse(input(-1))), '### Hạn\n\n**Chưa xác định**');
  assert.ok(validSources(fixed, new Set(ids)));
  assert.ok(!validSources(fixed, new Set(ids.slice(1))));
});

test('Đọc nhiều trang, giữ đủ văn bản dài và không nhận nguồn chưa đọc', async () => {
  const sessionId = randomUUID();
  const all = Array.from({ length: 31 }, () => ({
    id: randomUUID(),
    content: 'a'.repeat(5000),
    total: 31,
    created_at: new Date(),
  }));
  const db = {
    query: async (sql, params) => {
      if (sql.includes('FROM session_sources')) return { rows: all.slice(params[2], params[2] + params[1]) };
      return { rowCount: 1, rows: [{ space_id: randomUUID() }] };
    },
  };
  const ctx = { db, sessionId, uid: 'member', proposals: [] };
  const call = async (name, args) => (await tools.execute({ name, args }, [name], ctx)).response;
  const page = (offset) => call('read_session_posts', { sessionId, offset });
  const first = await page(0);
  assert.equal(first.posts[0].content.length, 5000);
  const propose = () =>
    call('propose_session_master', {
      sessionId,
      masterMarkdown: 'Gộp',
      ideas: [{ topic: 'Ý', options: [{ text: 'a', sourceIds: all.map((p) => p.id) }] }],
    });
  assert.ok((await propose()).error);
  const second = await page(first.nextOffset);
  const third = await page(second.nextOffset);
  assert.equal(third.nextOffset, null);
  assert.equal((await propose()).queued, true);
  assert.equal(ctx.proposals[0].readIds.length, 31);
});

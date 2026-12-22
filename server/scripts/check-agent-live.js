// Opt-in smoke test. Send only synthetic notes to Gemini, never open a database.
const { randomUUID } = require('node:crypto');
const { loadEnv } = require('../src/config/env');
const { createGemini } = require('../src/gemini');
const { AGENTS } = require('../src/agents');
const { runAgent, createBudget } = require('../src/agents/runner');

async function main() {
  if (!process.argv.includes('--live')) throw Error('Pass --live to use Gemini quota');
  const gemini = createGemini(loadEnv().gemini);
  if (gemini.mock) throw Error('Missing Gemini configuration');
  const due = new Date(Date.now() + 7 * 86400000).toISOString().slice(0, 10);
  const cases = [
    [
      'hoc-tap',
      'Mạng máy tính',
      'TCP truyền tin có xác nhận, UDP không bảo đảm chuyển phát. Chưa hiểu cơ chế truyền lại của TCP.',
      'Đọc ghi chú và tạo hai câu hỏi ôn tập về TCP, UDP.',
    ],
    [
      'thu-ky',
      'Họp dự án',
      'Lan (lan@example.test) gửi báo cáo ngày ' + due + '. Nhắc tôi lúc 08:00 hôm đó.',
      'Đọc ghi chú, đề xuất giao việc cho Lan và tạo lời nhắc cho tôi đúng ngày.',
    ],
  ];
  for (const [agent, title, content, objective] of cases) {
    const id = randomUUID();
    const note = { id, title, content, excerpt: content, updated_at: new Date(), shared: false };
    const db = {
      async query(sql) {
        if (!sql.trim().startsWith('SELECT')) throw Error('Unexpected write');
        if (sql.includes('u.email'))
          return { rows: [{ display_name: 'Lan', email: 'lan@example.test', role: 'edit' }] };
        return { rows: [note] };
      },
    };
    const proposals = [];
    const def = AGENTS[agent];
    const budget = createBudget(def.budget ?? 4);
    try {
      const result = await runAgent({
        gemini,
        def,
        brief: { objective, sources: { noteIds: [id] } },
        ctx: { uid: 'fixture', db, proposals },
        budget,
      });
      const q = result.output?.questions ?? [];
      const ok =
        result.status === 'done' &&
        !!result.output &&
        result.steps.some((s) => s.tool === 'read_notes' && s.ok) &&
        (agent === 'hoc-tap'
          ? q.length >= 2 && /TCP/i.test(JSON.stringify(q)) && /UDP/i.test(JSON.stringify(q))
          : proposals.some(
              (p) => p.type === 'task' && p.noteId === id && p.email === 'lan@example.test' && p.due === due,
            ) &&
            proposals.some(
              (p) =>
                p.type === 'reminder' &&
                p.noteId === id &&
                Date.parse(p.at) === Date.parse(due + 'T08:00:00+07:00'),
            ));
      console.log(
        JSON.stringify({
          agent,
          ok,
          turns: budget.used,
          tools: result.steps.map((s) => s.tool).filter(Boolean),
          questions: q.length,
          proposals: proposals.map((p) => p.type),
        }),
      );
      if (!ok) process.exitCode = 1;
    } catch (err) {
      console.log({ agent, code: err.code, status: err.status, retryAfter: err.retryAfter });
      process.exitCode = 1;
      if (err.status === 429) break;
    }
  }
}
main().catch(() => {
  console.error('Check --live and Gemini configuration');
  process.exitCode = 1;
});

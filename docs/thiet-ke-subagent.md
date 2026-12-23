# Thiết kế kiến trúc subagent cho NoteCraft

> Trạng thái: **đã làm bước 1–5**: 3 agent con gọi trực tiếp từ ghi chú, điều phối viên cho yêu cầu mở ("Hỏi agent"). **Bước 6 (chạy theo sự kiện, FCM) có chủ ý không làm**: hạn mức Gemini khoảng 5 lượt/phút sẽ bị các lần chạy nền dùng hết, đề xuất không ai yêu cầu dễ gây phiền, và FCM bắt buộc thêm Firebase. Chợ agent cũng chưa làm.
> Đã chấp nhận: server trả chi phí AI, ghi chú được gửi lên Gemini.

## 0. Thiết kế dựa trên đâu

Thiết kế không tự nghĩ ra. Các quyết định dưới đây lấy từ các nguồn sau (mỗi quyết định ghi rõ nguồn ở mục 9):

| Nguồn | Lấy gì |
|---|---|
| [Anthropic, *How we built our multi-agent research system*](https://www.anthropic.com/engineering/multi-agent-research-system) | Mô hình orchestrator–worker; nội dung bắt buộc của giao việc cho agent con; agent con trả kết quả cô đọng; quy tắc mở rộng công sức; chi phí ~15 lần so với chat |
| [Anthropic, *Building effective agents*](https://www.anthropic.com/engineering/building-effective-agents) | "Đơn giản trước"; phân biệt **workflow** (đường đi cố định bằng code) với **agent** (tự quyết); routing; điều kiện dừng; thiết kế công cụ (ACI) |
| [Claude Managed Agents, *Multiagent orchestration*](https://platform.claude.com/docs/en/managed-agents/multiagent-orchestration) | Agent con định nghĩa sẵn (predefined), có prompt và công cụ riêng; **chỉ một cấp**; mỗi agent con có ngữ cảnh riêng (thread); có giới hạn ngân sách |
| [Gemini API, *Function calling*](https://ai.google.dev/gemini-api/docs/function-calling) | Khai báo công cụ (name, description, JSON Schema); vòng lặp gọi công cụ nhiều lượt; gọi song song; `tool_choice`; trả lại nguyên phần trả lời của model (kể cả thought signature) |
| Code hiện tại: `server/src/gemini.js`, `services/quota.js`, `services/prompts.js`, `routes/ai.routes.js`, `migrations/004_note_shares.sql` | Ràng buộc thật: Gemini gọi qua REST, **hạn mức RPM theo từng model** (mặc định 5/phút), giới hạn 12 lượt/phút/người dùng, chia sẻ ghi chú có quyền view/edit |

## 1. Hai nguyên tắc rút ra từ nguồn

1. **Workflow trước, agent sau.** *Building effective agents* khuyên dùng cách đơn giản nhất và chỉ tăng độ phức tạp khi cần. Phần lớn yêu cầu trong NoteCraft đi theo đường đã biết trước (tóm tắt, tạo câu hỏi, biên bản), nên **định tuyến bằng code** khi được. Chỉ dùng LLM điều phối khi yêu cầu mở, không định trước được.
2. **Đa agent rất tốn.** Theo bài của Anthropic, hệ đa agent dùng khoảng **15 lần** số token so với chat. Với hạn mức Gemini hiện tại (vài lượt/phút), **mỗi lượt gọi model là tài nguyên khan hiếm**. Thiết kế phải đếm và giới hạn số lượt gọi.

## 2. Kiến trúc tổng thể

```
Android app
  │  POST /api/v1/agent/runs  (yêu cầu, noteIds, agent?)
  │  GET  /api/v1/agent/runs/:id  (+ SSE tiến độ)
  │  POST /api/v1/agent/runs/:id/approve
  ▼
┌──────────────────────── server (Express) ────────────────────────┐
│ routes/agent.routes.js  → requireUser, limitRequests, validate   │
│                                                                  │
│ agents/runner.js  (BỘ CHẠY: vòng lặp, ngân sách, điều kiện dừng) │
│   ├─ Bước 1 — Router (code): @agent hoặc loại sự kiện → agent    │
│   │           không khớp → Điều phối viên (LLM)                  │
│   ├─ Điều phối viên: lập kế hoạch → giao việc (brief) → gộp KQ    │
│   └─ Agent con (1 cấp): hoc-tap · thu-ky · kiem-tra               │
│        mỗi agent: prompt riêng + bộ công cụ riêng + ngữ cảnh riêng│
│                                                                  │
│ agents/tools/*.js  (LỚP CÔNG CỤ: kiểm tra quyền bằng code)        │
│   read_notes · search_notes · create_flashcards · create_reminder │
│   propose_note_edit · share_task (cần duyệt)                     │
│                                                                  │
│ gemini.js  (thêm generateWithTools, dùng chung quota.js)          │
│ PostgreSQL: agent_runs, agent_steps, agent_outputs, approvals     │
└──────────────────────────────────────────────────────────────────┘
```

## 3. Hai lối vào: định tuyến bằng code và LLM điều phối

| Lối vào | Khi nào | Số lượt gọi model |
|---|---|---|
| **Gọi trực tiếp** `@hoc-tap tạo câu hỏi chương 3` | Người dùng chỉ định agent | 1 agent con: 1–4 lượt |
| **Sự kiện** (ghi chú mới, gần hạn, trước buổi họp) | Bảng ánh xạ cố định: sự kiện → agent | 1 agent con: 1–4 lượt |
| **Yêu cầu mở** `/agent chuẩn bị họp thứ 5` | Không khớp luật nào | Câu hỏi thông tin: 1 lượt, điều phối viên tự trả lời. Nhờ làm việc: điều phối (2) + 1–3 agent con |

Trong 3 lối vào, chỉ lối thứ ba dùng LLM điều phối. Đây chính là cách *Building effective agents* chia: routing (workflow) dùng cho việc đã biết trước, orchestrator–workers dùng cho việc mà "các việc con không định trước".

## 4. Agent con

### 4.1 Định nghĩa (agent định nghĩa sẵn, nằm trong code)

Theo mô hình *predefined agent* của Managed Agents: mỗi agent con có **prompt riêng, bộ công cụ riêng**, được đăng ký trong một danh sách cố định. **Không cho tạo agent tại chỗ** (tức tắt *inline agents*), để agent nào cũng chỉ có đúng những công cụ đã khai báo.

```js
// server/src/agents/definitions/hoc-tap.js
module.exports = {
  id: 'hoc-tap',
  // Điều phối viên đọc mô tả này để chọn agent (theo nguồn: mỗi công cụ/agent cần mô tả rõ, mục đích riêng)
  description: 'Kiểm tra người học chưa hiểu chỗ nào trong ghi chú và tạo câu hỏi ôn tập.',
  system: `...prompt riêng...`,
  tools: ['read_notes', 'search_notes', 'create_flashcards'],
  maxTurns: 4,            // điều kiện dừng
  output: 'study_result', // tên schema kết quả
};
```

| Agent | Việc | Công cụ | Hành động ra ngoài |
|---|---|---|---|
| `hoc-tap` | Tìm chỗ chưa hiểu, tạo câu hỏi, gợi ý ôn | read_notes, search_notes, create_flashcards | Không có |
| `thu-ky` | Biên bản, agenda, rút ra việc cần làm, đề xuất phân việc | read_notes, search_notes, create_reminder, share_task | `share_task` **cần duyệt** |
| `kiem-tra` | Phát hiện mâu thuẫn, thông tin cũ, trùng lặp | read_notes, search_notes, propose_note_edit | Không tự sửa; `propose_note_edit` chỉ tạo đề xuất |

### 4.2 Giao việc (brief) từ điều phối viên đến agent con

Theo bài của Anthropic, mỗi agent con cần **mục tiêu, định dạng đầu ra, hướng dẫn công cụ và nguồn, và ranh giới việc**. Nếu giao việc quá ngắn hoặc mơ hồ, các agent con làm trùng việc nhau. Vì vậy điều phối viên **bắt buộc** gọi công cụ `delegate` với đủ 4 trường, và server kiểm tra bằng zod:

```json
{
  "agent": "kiem-tra",
  "objective": "Tìm việc còn treo và thông tin đã cũ trong ghi chú dự án X trước buổi họp 19/12",
  "output_format": "danh sách {vấn đề, ghi chú nguồn, mức độ}",
  "sources": { "noteIds": ["..."], "folderId": "..." },
  "boundaries": "Không tạo agenda; không sửa ghi chú"
}
```

**Chỉ trả đúng thứ người dùng yêu cầu** (đã làm). Hỏi "OSPF dùng thuật toán gì?" thì chỉ có câu trả lời, không kèm câu hỏi ôn hay danh sách lỗi:

- Điều phối viên nhận **toàn văn** tối đa 6 ghi chú liên quan nhất (tổng 20.000 ký tự, phần còn lại chỉ có trích đoạn) và tự trả lời câu hỏi thông tin. Chỉ giao việc khi người dùng nhờ một thứ do agent con làm ra.
- `delegate` có thêm trường bắt buộc `wants`: `hoc-tap` → `cau_hoi_on`, `cho_chua_ro`; `kiem-tra` → `tim_loi`; `thu-ky` → `bien_ban`, `giao_viec`, `loi_nhac`. Code (`narrow` trong `definitions/shape.js`) bỏ hẳn công cụ và trường kết quả không được yêu cầu, không trông vào việc model tự giác.
- Điều phối viên chỉ nhận lại kết luận và **số lượng** của từng loại kết quả, không nhận nội dung, nên không chép đáp án vào câu trả lời. App hiện chi tiết từ kết quả gốc của agent con.
- Mỗi `wants` có `asks`: các từ cho thấy người dùng thật sự xin thứ đó. Yêu cầu không chứa từ nào thì lần giao đầu bị từ chối (`refused`) kèm lời nhắc tự trả lời; model gọi lại lần nữa thì cho qua, vì người dùng có thể diễn đạt khác. Có @Skill thì không đối chiếu.
- Điều phối viên nhận thêm **tiêu đề của mọi ghi chú còn lại** (tối đa 150), nên câu hỏi dạng liệt kê ("các bài học tôi đã học") không bị giới hạn trong các ghi chú khớp từ khóa và ghi chú gần đây.
- Câu trả lời hứa "đã soạn sẵn bên dưới" mà bên dưới không có gì: nếu người dùng có nhờ thật thì server buộc model gọi `delegate` (function calling mode `ANY`), không thì yêu cầu viết lại. Vẫn hứa suông thì server bỏ câu đó và nói thẳng là chưa soạn được.

### 4.3 Ngữ cảnh riêng, kết quả cô đọng

- Mỗi agent con chạy với **lịch sử hội thoại riêng**, không thấy hội thoại của điều phối viên (giống session thread trong Managed Agents).
- Agent con **trả về kết quả cô đọng theo schema**, không trả toàn bộ quá trình. Kết quả lớn (đề cương, biên bản) được **lưu vào `agent_outputs`** và chỉ trả **id tham chiếu** cho điều phối viên. Đây là cách bài của Anthropic gợi ý: lưu đầu ra ra ngoài và gửi tham chiếu nhẹ về cho điều phối viên.
- **Chỉ một cấp:** agent con không được gọi agent khác. Managed Agents cũng giới hạn delegation một cấp.

## 5. Bộ chạy (runner): vòng lặp, ngân sách, điều kiện dừng

Vòng lặp gọi công cụ theo đúng cơ chế function calling của Gemini: model trả lời `functionCall`, server chạy công cụ, gửi lại `functionResponse`, rồi lặp lại. **Phải gửi lại nguyên phần trả lời của model** (kể cả thought signature của Gemini 3), nếu không lượt sau sẽ lỗi 400.

```
runAgent(def, brief, run):
  history = [brief]
  for turn in 1..def.maxTurns:
     budget.take(1)                    ← trừ ngân sách lượt gọi của run
     res = gemini.generateWithTools(def.system, history, tools(def))
     history.push(res.modelContent)    ← giữ nguyên, kể cả signature
     if res có functionCalls:
        for call in calls (song song nếu độc lập):
           result = tools.execute(call, run.user, def)   ← kiểm tra quyền
           công cụ cần duyệt chỉ ghi đề xuất vào ctx.proposals, không hành động
        history.push(functionResponses)
     else:
        return parse(res.text, def.output)  ← kết quả cô đọng theo schema
  return { status: 'incomplete', reason: 'max_turns' }
```

**Duyệt (đã làm, khác bản nháp đầu).** Run không dừng ở `waiting_approval`: các công cụ cần duyệt (`propose_note_edit`, `share_task`, `create_reminder`) kiểm tra quyền và dữ liệu rồi chỉ ghi đề xuất. Run chạy xong, đề xuất được lưu trong `agent_outputs.content` (status `suggested`), lấy từ công cụ chứ không từ chữ model viết. Người dùng chọn từng mục trên app; app gửi `PATCH /outputs/:id { status: accepted, approvedIds }`, rồi mới sửa ghi chú, ghi checklist việc, đặt lời nhắc. Lý do: không giữ run và lịch sử model treo chờ người dùng (có thể nhiều ngày), và mọi thay đổi ghi chú đi qua luồng đồng bộ sẵn có của app nên không xung đột với bản offline. Người được giao xem việc của mình qua `GET /assigned?noteId=` (chỉ việc đã duyệt, đúng email, còn quyền đọc ghi chú).

**Ngân sách mỗi run** (tương tự *session budget* trong Managed Agents, và quy tắc mở rộng công sức trong bài của Anthropic):

| Loại yêu cầu | Số agent con tối đa | Tổng lượt gọi model tối đa |
|---|---|---|
| Gọi trực tiếp | 1 | 4–8 tùy agent (`budget` trong định nghĩa) |
| Yêu cầu mở | 3 | 16 (điều phối 4 lượt; mỗi agent con 3–4 lượt, luôn chừa 1 lượt để tổng hợp) |

Để không tốn lượt gọi chỉ để xin đọc, máy chủ **đọc sẵn** ghi chú nguồn, người có trong ghi chú và ghi chú cùng chủ đề rồi đưa thẳng vào ngữ cảnh của agent. Điều phối viên nhận sẵn danh sách ghi chú ứng viên. Các lần đọc sẵn này đi qua đúng lớp công cụ nên quyền vẫn được kiểm tra.

**Hết hạn mức RPM thì chờ rồi chạy tiếp** (đã làm): run chờ đúng số giây Gemini yêu cầu, trong giới hạn khoảng 150 giây kể từ khi bắt đầu, và phát sự kiện SSE `wait` để app đếm ngược cho người dùng. Người mở lại app giữa lúc chờ vẫn nhận được sự kiện này. Lỗi tạm thời (quá thời gian, 5xx, Gemini kết thúc mà không viết gì) được gọi lại tối đa 2 lần; trả lời rỗng thì lần gọi lại có thêm lời nhắc. Quá giới hạn chờ thì run dừng và trả phần đã xong.

**Xử lý lỗi** (bài của Anthropic: lỗi của agent cộng dồn, nên cần cho agent biết khi công cụ lỗi):
- Công cụ lỗi thì trả lỗi rõ ràng vào `functionResponse` để model tự xử lý, không làm sập run.
- Lượt cuối của mỗi agent tắt công cụ và yêu cầu trả kết quả, để không hết lượt khi chưa có câu trả lời. Kết quả sai định dạng JSON được yêu cầu viết lại một lần.
- **Một agent con thất bại không làm hỏng cả run.** Kết quả và đề xuất của agent đã xong được giữ, phần chưa làm được ghi rõ cho người dùng. Nếu chính lượt tổng hợp hỏng, máy chủ tự ghép câu trả lời từ kết quả của agent con và run có trạng thái `incomplete`, không phải `failed`.
- **Chưa làm: chạy tiếp sau khi máy chủ khởi động lại.** Mỗi bước vẫn được ghi vào `agent_steps`, nhưng run đang dở lúc máy chủ tắt bị đánh dấu `failed` và người dùng phải gửi lại.

**App mất kết nối hoặc bị đóng giữa chừng** không ảnh hưởng tới run, vì run chạy trên máy chủ. App tự nối lại SSE; khi mở lại, app tìm run đang chạy hoặc kết quả đang chờ duyệt rồi hiện tiếp.

## 6. Lớp công cụ

Theo nguồn: giao diện giữa agent và công cụ quan trọng ngang giao diện người dùng. Mỗi công cụ có **mục đích riêng biệt và mô tả rõ**, và nên **thiết kế sao cho khó dùng sai** (poka-yoke).

| Công cụ | Làm gì | Kiểm tra bằng code | Duyệt? |
|---|---|---|---|
| `read_notes(noteIds)` | Đọc ghi chú theo id | Ghi chú của người dùng, hoặc được chia sẻ (`note_shares`, chưa thu hồi) | Không |
| `search_notes(query, folderId?)` | Tìm toàn văn (đã có FTS, migration 002) | Chỉ trong phạm vi được đọc | Không |
| `create_flashcards(noteId, cards[])` | Tạo thẻ ôn | Ghi vào kho của chính người dùng | Không |
| `create_reminder(text, at, noteId)` | Tạo nhắc nhở (app đã có ReminderScheduler) | `at` phải ở tương lai | Không (chỉ cho chính mình) |
| `propose_note_edit(noteId, patch, reason)` | **Đề xuất** sửa, không sửa trực tiếp | Cần quyền edit mới đề xuất được | Người dùng chấp nhận |
| `share_task(noteId, assigneeEmail, task, due)` | Giao việc cho thành viên | Người nhận phải đang được chia sẻ ghi chú đó | **Bắt buộc** |

Các luật bảo vệ:
- Agent **chỉ thấy công cụ trong `def.tools`**. Gọi công cụ ngoài danh sách thì server từ chối, không dựa vào lời dặn trong prompt.
- Nội dung ghi chú đưa vào model được **bọc làm dữ liệu** (giống `noteBlock()` hiện có). Ghi chú được chia sẻ từ người khác có thể chứa câu lệnh lừa AI, nên mọi hành động ra ngoài đều đi qua duyệt.
- **Nội dung phòng** (`agents/rooms.js`): chỉ điều phối viên đọc, theo đúng quy tắc người dùng tự mở buổi xem được. Đọc thẻ cả phòng xem được và bản chung; **không** đọc thẻ "Riêng tư" và "Chỉ góp tổng hợp" của người khác. Quyền kiểm tra lại ở mỗi lần đọc, nên rời phòng hay đổi chế độ là hết đọc ngay. Máy chủ đưa sẵn tối đa 6 thẻ khớp yêu cầu kèm tên người ghi, tên buổi. Agent con chỉ nhận thẻ mà điều phối viên giao, và không sửa, giao việc hay đặt nhắc trên thẻ đó: muốn làm thì "Lưu về sổ" trước.
- Công cụ nhận **id**, không nhận đường dẫn hay câu SQL. Server tự gắn `uid`, model không tự truyền `uid`.

## 7. Dữ liệu (migration mới `005_agents.sql`)

| Bảng | Cột chính |
|---|---|
| `agent_runs` | id, uid, entry (`direct`/`event`/`open`), agent, request, status (`running`/`waiting_approval`/`done`/`failed`/`incomplete`), budget_used, created_at |
| `agent_steps` | run_id, seq, agent, kind (`model`/`tool_call`/`tool_result`/`delegate`), payload JSONB |
| `agent_outputs` | id, run_id, agent, type (`study_result`/`minutes`/`issues`), content JSONB, status (`suggested`/`accepted`/`dismissed`) |
| `agent_approvals` | id, run_id, tool, args JSONB, status (`pending`/`approved`/`rejected`), decided_at |

## 8. Phía Android

- **Thẻ gợi ý** dưới ghi chú: *"Agent học tập đã tạo 8 câu hỏi. Xem / Bỏ qua"*. Kết quả không bao giờ tự ghi đè ghi chú.
- **Tiến độ theo từng phần việc** qua SSE: mỗi agent con một dòng (đang làm, xong, chưa xong), kèm đếm ngược khi chờ hạn mức. Nguồn khuyên hiển thị rõ các bước lập kế hoạch của agent.
- **Màn hình duyệt** cho `share_task` và `propose_note_edit`.
- **Thông báo FCM** khi run nền chạy xong hoặc đang chờ duyệt.
- Có thể dùng lại `ChatScreen` hiện có làm nơi gõ `@agent` và `/agent`.

## 9. Bảng đối chiếu quyết định với nguồn

| Quyết định | Nguồn |
|---|---|
| Định tuyến bằng code trước, LLM điều phối sau | *Building effective agents*: đơn giản trước; routing và orchestrator–workers |
| Agent con định nghĩa sẵn, tắt agent tạo tại chỗ | Managed Agents: predefined agent, `inline_agents: disabled` |
| Chỉ một cấp | Managed Agents: "Delegation is one level deep" |
| Giao việc gồm 4 trường bắt buộc | Bài multi-agent research của Anthropic, phần prompt engineering |
| Ngữ cảnh riêng, kết quả cô đọng, đầu ra lớn trả bằng tham chiếu | Bài multi-agent research: subagent làm bộ lọc, ghi đầu ra ra ngoài |
| Ngân sách lượt gọi, giới hạn số agent theo loại yêu cầu | Bài multi-agent research (mở rộng công sức, chi phí ~15 lần); Managed Agents (session budget) |
| `maxTurns`, trạng thái `incomplete` | *Building effective agents*: điều kiện dừng, giới hạn số vòng |
| Công cụ mô tả rõ, khó dùng sai, quyền kiểm tra bằng code | *Building effective agents*, Phụ lục 2 (ACI, poka-yoke) |
| Gửi lại nguyên phần trả lời của model trong vòng lặp | Gemini function calling (thought signatures) |
| Lưu từng bước (chưa dùng để chạy tiếp), báo lỗi công cụ cho model | Bài multi-agent research: xử lý lỗi, checkpoint |
| Đánh giá bằng khoảng 20 tình huống thật ngay từ đầu | Bài multi-agent research: phần đánh giá |

## 10. Đánh giá

Theo nguồn: nên bắt đầu sớm với khoảng 20 tình huống, chấm **kết quả cuối** chứ không chấm đường đi.
- Soạn 20 tình huống thật (5 cho mỗi agent, 5 yêu cầu mở) với ghi chú mẫu.
- Chấm theo các tiêu chí: đúng nội dung ghi chú, đúng agent được chọn, không vượt quyền, số lượt gọi model.
- Chạy lại bộ này mỗi lần sửa prompt.

## 11. Rủi ro còn lại cần biết

| Rủi ro | Ghi chú |
|---|---|
| **Hạn mức Gemini thấp** (mặc định 5 RPM/model trong `quota.js`) | Hạn mức dùng chung cho mọi người dùng của máy chủ. Một yêu cầu mở dùng tối đa 16 lượt gọi, nên khi đông người sẽ phải chờ; app báo đang chờ và cho đóng bảng. Muốn nhanh hơn cần nâng gói Gemini |
| Model rẻ (`flash-lite`) điều phối kém | Có thể dùng model mạnh hơn cho điều phối viên và model rẻ cho agent con (bài của Anthropic dùng model mạnh làm lead, model nhẹ hơn làm subagent) |
| Nội dung người khác ghi trong phòng được gửi tới Gemini | Chỉ phần cả phòng xem được, khi một thành viên hỏi agent; màn hình chọn chế độ chia sẻ nói rõ điều này |
| Prompt injection qua ghi chú được chia sẻ hoặc thẻ trong phòng | Giảm thiểu bằng duyệt và quyền kiểm tra bằng code, không loại bỏ hoàn toàn |
| Kết quả sai | Luôn là gợi ý, người dùng duyệt |

## 12. Thứ tự làm đề xuất

1. `generateWithTools` trong `gemini.js`, lớp công cụ (`read_notes`, `search_notes`), runner, agent `hoc-tap` qua lối gọi trực tiếp.
2. Bảng `agent_*`, SSE tiến độ, thẻ gợi ý trên Android.
3. Agent `kiem-tra` cùng `propose_note_edit`.
4. Agent `thu-ky` cùng duyệt `share_task`.
5. Điều phối viên LLM cho yêu cầu mở.
6. ~~Lối vào theo sự kiện (chạy nền) và FCM.~~ Không làm (xem phần Trạng thái).

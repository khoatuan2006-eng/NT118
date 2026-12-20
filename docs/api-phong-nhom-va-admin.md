# NoteCraft — API Phòng nhóm, Agent và Web Admin

Phần mở rộng của [thiet-ke-api.md](thiet-ke-api.md), theo đặc tả *Database & REST API — NoteCraft & Web Admin*.
Mọi quy tắc chung (HTTPS, `Authorization: Bearer <accessToken>`, Zod, giới hạn tần suất, lỗi RFC 9457) giữ nguyên.
Code: `server/src/routes/{spaces,agent,admin}.routes.js`, nghiệp vụ trong `server/src/services/*.service.js`.

## 1. Cơ sở dữ liệu (migration 008–010)

| Migration                 | Nội dung                                                                                                                                       |
| ------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------- |
| `008_admin_roles.sql`     | `users.role` (`user`/`admin`), `is_locked`, `locked_reason`, `locked_at`                                                                       |
| `009_spaces.sql`          | `spaces` (mã vào phòng `join_code` 6 ký tự, duy nhất), `space_members`, `space_sessions` (Bản tổng hợp chuẩn `master_markdown` + `master_version`), `space_posts`, `space_post_votes`, `space_post_comments`, `notes.forked_from_post_id` |
| `010_ai_reports_audit.sql` | `ai_usage_logs`, `system_skills` (3 @Skill mẫu), `content_reports`, `admin_audit_logs`                                                         |

Chạy: `npm run db:migrate` trong `server/`. Migration chỉ thêm bảng/cột, không đổi dữ liệu cũ. (005–007 là Subagent và ghi âm.)

## 2. Tài khoản bị khóa

Admin khóa tài khoản → mọi phiên bị thu hồi. Đăng nhập, làm mới phiên và mọi API cần đăng nhập trả
`403 ACCOUNT_LOCKED` (app nên hiện thông báo riêng thay vì "phiên hết hạn"). Trạng thái khóa được nhớ tối đa 30 giây
mỗi tiến trình server (`services/accounts.js`).

## 3. Phòng nhóm — `/api/v1`

Chỉ thành viên mới xem được phòng; người ngoài nhận `404` như phòng không tồn tại. Phòng **lưu trữ** (chủ phòng) hoặc
**bị khóa** (Admin) chỉ còn đọc: ghi vào trả `409 SPACE_ARCHIVED` / `403 SPACE_LOCKED`.

| API                                                | Cách dùng                                                                                     |
| -------------------------------------------------- | --------------------------------------------------------------------------------------------- |
| `GET /spaces?archived=`                            | Phòng đang tham gia                                                                           |
| `POST /spaces`                                     | `{ name, description? }` → 201, sinh `joinCode`; người tạo là chủ phòng + host                |
| `POST /spaces/join`                                | `{ joinCode }` (gõ tay hoặc quét QR). Sai mã → `404 INVALID_JOIN_CODE`; giới hạn tần suất riêng |
| `GET /spaces/:spaceId`                             | Chi tiết + danh sách thành viên                                                               |
| `PATCH /spaces/:spaceId`                           | Host: `{ name?, description?, archived?, regenerateJoinCode?: true }`                         |
| `DELETE /spaces/:spaceId`                          | Chủ phòng lưu trữ phòng (không xóa dữ liệu)                                                   |
| `PATCH /spaces/:spaceId/members/:userUid`          | Chủ phòng đổi vai trò `{ role: host \| member }`                                              |
| `DELETE /spaces/:spaceId/members/:userUid`         | Host mời ra; `userUid = me` để tự rời phòng (chủ phòng không tự rời được)                      |
| `GET, POST /spaces/:spaceId/sessions`              | Buổi học / cuộc họp `{ title }`                                                               |
| `GET, PATCH, DELETE /sessions/:sessionId`          | Đọc kèm Bản tổng hợp chuẩn / đổi tên / xóa buổi (host)                                        |
| `PATCH /sessions/:sessionId/master`                | Host sửa `{ markdown }`. Gửi `If-Match: "<version>"`; lệch phiên bản → `409 VERSION_CONFLICT`. Trả `ETag` mới |
| `GET /sessions/:sessionId/posts?sort=top\|new`     | Thẻ ghi chú, phân trang `cursor`/`limit` (≤ 100)                                              |
| `POST /sessions/:sessionId/posts`                  | Thả thẻ `{ title?, content }` (Markdown + LaTeX, tối đa 20 000 ký tự)                         |
| `PATCH, DELETE /posts/:postId`                     | Tác giả sửa; tác giả hoặc host gỡ (xóa mềm)                                                    |
| `POST /posts/:postId/vote`                         | Bật/tắt 👍; `{ voted: true\|false }` để đặt hẳn. Không tự vote thẻ của mình                    |
| `GET, POST /posts/:postId/comments`                | Hỏi đáp dưới thẻ `{ content }`                                                                |
| `DELETE /comments/:commentId`                      | Tác giả hoặc host                                                                             |
| `POST /posts/:postId/fork`                         | Sao thẻ về sổ cá nhân `{ folderId? }` → ghi chú mới (có `forked_from_post_id`), app nhận qua `/sync` |
| `POST /reports`                                    | Báo cáo vi phạm `{ targetType: space\|post\|comment, targetId, reason }`; mỗi người một báo cáo đang chờ cho một nội dung |

Ảnh trong thẻ và Bản tổng hợp dùng chung `GET /api/v1/photos/:name`: thành viên phòng đọc được ảnh do thành viên khác
đưa vào thẻ/Bản tổng hợp của phòng đó.

## 4. Agent @Skill — `/api/v1/ai`

Khác với **Subagent** `/api/v1/agent/runs…` ([thiet-ke-subagent.md](thiet-ke-subagent.md)): Subagent chạy nền, lưu từng bước và cần duyệt đề xuất; `/ai/agent/run` theo đặc tả Web Admin là một lượt hỏi đáp đồng bộ, có thể gọi bằng @Skill do Admin quản lý. Giới hạn tần suất riêng: `limits.agentRun` (Subagent dùng `limits.agent`).

| API                    | Cách dùng                                                                                                   |
| ---------------------- | ----------------------------------------------------------------------------------------------------------- |
| `GET /ai/skills`       | @Skill đang bật: `{ skills: [{ id, slug, title, description }] }`                                           |
| `POST /ai/agent/run`   | `{ message, skill?, history?, spaceId?, sessionId?, note?: { id?, title?, content? } }`                     |

Kết quả: `{ reply, steps: [{ tool, ok, ms, … }], proposals: [...], model, skill, interrupted? }`.

- Vòng lặp Gemini function calling tối đa `AGENT_MAX_STEPS` vòng (mặc định 5), có giới hạn thời gian tổng.
- Công cụ: `search_notes`, `read_note`, `get_space_digest`, `propose_note_edit`, `propose_reminder`. Mọi công cụ
  chỉ đọc dữ liệu của chính người gọi (phòng phải là thành viên).
- **Agent không ghi dữ liệu.** Sửa ghi chú/đặt lịch trả về `proposals` kèm Diff; người dùng xem rồi app tự áp dụng
  qua `/sync` hoặc REST (có `If-Match`).
- Mỗi lượt gọi AI (kể cả `/ai/chat`, `/summarize`…) được ghi vào `ai_usage_logs` (không lưu nội dung câu hỏi/trả lời).

## 5. Web Admin — `/api/v1/admin/*`

Web Admin (React, thư mục `web-admin/`) được server phục vụ tại **`/admin/`**. Đăng nhập bằng **email + mật khẩu**
qua `POST /api/v1/auth/admin-login` (không dùng Google); tài khoản phải có `role = 'admin'` và không bị khóa
(`requireAdmin` đọc lại DB ở mỗi request). Người không phải Admin nhận `403 ADMIN_ONLY` cho **mọi** đường dẫn `/admin/*`.

### `POST /api/v1/auth/admin-login`

Body `{ email, password, deviceName? }` → `{ accessToken, accessExpiresAt, refreshToken, refreshExpiresAt }` (làm mới
và đăng xuất dùng chung `/auth/refresh`, `/auth/logout`).

| Mã lỗi | Khi nào |
| --- | --- |
| `401 INVALID_CREDENTIALS` | Sai email/mật khẩu, không phải Admin, hoặc chưa đặt mật khẩu (cùng một lỗi để không lộ email nào là Admin) |
| `403 ACCOUNT_LOCKED` | Đúng mật khẩu nhưng tài khoản bị khóa |
| `429 LOGIN_THROTTLED` | Sai 5 lần/email hoặc 20 lần/IP trong 15 phút (`limits.adminLogin`); có header `Retry-After` |

Mật khẩu băm bằng scrypt (`server/src/auth/passwords.js`, migration `011_admin_passwords.sql`), tối thiểu 10 ký tự. Mỗi
lần đăng nhập ghi `admin.login` vào nhật ký quản trị. Mất quyền Admin (Web Admin hoặc `demote`) thì mật khẩu bị xóa.

Quản lý Admin bằng dòng lệnh trong `server/`:

- `npm run admin -- create <email> [tên]`: tạo tài khoản Admin chỉ dùng Web Admin rồi hỏi mật khẩu.
- `npm run admin -- promote <email>` rồi `npm run admin -- password <email>`: cho tài khoản app đã có làm Admin.
- `npm run admin -- password <email>`: đổi mật khẩu, đăng xuất mọi phiên Web Admin cũ.
- `npm run admin -- token <email>`: refresh token cho ô "Đăng nhập bằng token" khi phát triển (bị chặn khi
  `NODE_ENV=production`).

Email trong `ADMIN_EMAILS` vẫn được tự cấp quyền khi đăng nhập **app** bằng Google, nhưng vẫn phải đặt mật khẩu để vào
Web Admin.

**Quyền riêng tư:** Admin chỉ thấy **số liệu** về ghi chú cá nhân (số lượng, dung lượng), không bao giờ thấy tiêu đề
hay nội dung. Nội dung chỉ hiện khi đó là thẻ/bình luận/phòng **bị báo cáo** trong phòng nhóm.

| API                                              | Cách dùng                                                                                                       |
| ------------------------------------------------ | --------------------------------------------------------------------------------------------------------------- |
| `GET /admin/me`                                  | Admin đang đăng nhập + `timezone` thống kê                                                                      |
| `GET /admin/stats/overview?days=7\|30`           | KPI + chuỗi theo ngày (người dùng mới/hoạt động, ghi chú, thẻ, lượt AI/lỗi)                                     |
| `GET /admin/users?q=&role=&locked=&cursor=&limit=` | Tìm theo email/tên/UID (không phân biệt dấu); kèm mức dùng tài nguyên                                          |
| `GET /admin/users/:uid`                          | Chi tiết, thiết bị đang đăng nhập, AI 30 ngày theo tính năng                                                    |
| `PATCH /admin/users/:uid`                        | `{ role?, locked?, lockedReason? }`. Không tự đổi quyền/khóa mình (`422 CANNOT_MODIFY_SELF`), không bỏ Admin cuối cùng (`409 LAST_ADMIN`). Khóa → thu hồi mọi phiên |
| `DELETE /admin/users/:uid/sessions`              | Đăng xuất mọi thiết bị → `{ revoked }`                                                                          |
| `GET /admin/spaces?q=&locked=&archived=&cursor=` | Danh sách phòng + số thành viên/buổi/thẻ/báo cáo chờ                                                            |
| `GET, PATCH /admin/spaces/:spaceId`              | Chi tiết (không có nội dung thẻ); `{ locked?, lockedReason?, archived? }`                                       |
| `GET /admin/reports?status=pending&targetType=&spaceId=&cursor=` | Hàng đợi báo cáo (cũ trước), kèm nội dung bị báo cáo dạng chữ thuần                                |
| `PATCH /admin/reports/:reportId`                 | `{ status: resolved\|dismissed, action?: none\|remove_content\|lock_space, note? }` — áp cho mọi báo cáo đang chờ về cùng nội dung → `{ report, affected }` |
| `GET /admin/reports/:reportId/photos/:name`      | Ảnh trong nội dung bị báo cáo                                                                                   |
| `GET /admin/storage/summary`                     | Dung lượng DB, ảnh, bảng lớn nhất, tài khoản nhiều ảnh, ghi chú/thùng rác                                       |
| `POST /admin/storage/cleanup-orphan-photos`      | `{ dryRun = true, olderThanDays = 7 }` — ảnh không còn ghi chú/thẻ/Bản tổng hợp nào tham chiếu                 |
| `POST /admin/storage/purge-expired-trash`        | Xóa vĩnh viễn ghi chú trong thùng rác quá 30 ngày (máy chủ cũng tự chạy mỗi 6 giờ)                              |
| `GET /admin/ai/usage?from=&to=&action=`          | `YYYY-MM-DD`, tối đa 92 ngày: tổng, theo ngày, tính năng, mã lỗi, công cụ Agent, tài khoản, @Skill, model       |
| `GET /admin/ai/quota-status?check=true`          | Khóa Gemini đang dùng, RPM từng model, lỗi 429/504 trong 60 phút; `check=true` gọi thử Google                   |
| `GET, POST /admin/skills`                        | Danh sách (kèm lượt dùng 30 ngày) / tạo `{ slug, title, description?, promptTemplate, isActive? }` → 201        |
| `PATCH, DELETE /admin/skills/:skillId`           | Sửa / xóa (204). `{{input}}` trong mẫu được thay bằng câu người dùng gõ                                         |
| `GET /admin/audit-logs?cursor=&limit=`           | Nhật ký mọi thao tác thay đổi dữ liệu của Admin (kể cả qua dòng lệnh)                                           |

Danh sách phân trang trả `{ items, hasMore, nextCursor }`; gửi lại `cursor=<nextCursor>` để lấy trang sau.

## 6. Mã lỗi mới

| HTTP | code                                                                                     | Ý nghĩa                                         |
| ---- | ---------------------------------------------------------------------------------------- | ----------------------------------------------- |
| 403  | `ACCOUNT_LOCKED`                                                                         | Tài khoản bị Admin khóa                          |
| 403  | `ADMIN_ONLY`                                                                             | Cần quyền Admin                                  |
| 403  | `HOST_ONLY`, `OWNER_ONLY`, `NOT_AUTHOR`                                                  | Không đủ vai trò trong phòng                     |
| 403  | `SPACE_LOCKED`                                                                           | Phòng bị Admin khóa (chỉ đọc)                    |
| 404  | `SPACE_NOT_FOUND`, `SESSION_NOT_FOUND`, `POST_NOT_FOUND`, `COMMENT_NOT_FOUND`, `MEMBER_NOT_FOUND`, `TARGET_NOT_FOUND`, `REPORT_NOT_FOUND`, `SKILL_NOT_FOUND`, `FOLDER_NOT_FOUND`, `PHOTO_MISSING` | Không có hoặc không có quyền xem |
| 404  | `INVALID_JOIN_CODE`                                                                      | Sai mã vào phòng                                 |
| 409  | `SPACE_ARCHIVED`, `SPACE_FULL`, `SPACE_LIMIT`                                            | Phòng đã lưu trữ / đầy / đã tạo quá nhiều phòng  |
| 409  | `VERSION_CONFLICT`                                                                       | Bản tổng hợp đã bị người khác sửa                |
| 409  | `REPORT_ALREADY_HANDLED`, `SKILL_SLUG_TAKEN`, `LAST_ADMIN`                               | Xung đột trạng thái                              |
| 422  | `CANNOT_MODIFY_SELF`, `CANNOT_CHANGE_OWNER`, `CANNOT_REMOVE_OWNER`, `OWNER_CANNOT_LEAVE`, `CANNOT_VOTE_OWN_POST`, `INVALID_ACTION` | Thao tác không hợp lệ |

## 7. Biến môi trường mới

`ADMIN_EMAILS`, `CORS_ORIGINS`, `ADMIN_WEB_DIR`, `STATS_TIMEZONE`, `AGENT_MAX_STEPS`, `BACKGROUND_JOBS`,
`AI_LOG_RETENTION_DAYS` — giải thích trong `server/.env.example`. Triển khai thật: xem [infra/README.md](../infra/README.md).

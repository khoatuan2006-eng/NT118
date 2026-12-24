# NoteCraft Server

REST API cho ứng dụng NoteCraft: đăng nhập, đồng bộ offline-first, ghi chú, thư mục, thùng rác, ảnh và ghi âm, chia sẻ,
phòng nhóm, trợ lý AI (Gemini), Agent và API quản trị. Server cũng phục vụ bản build Web Admin tại `/admin/`.

**Công nghệ:** Node.js 22+, Express 5, PostgreSQL 17 (`pg`), Zod (kiểm tra dữ liệu), `jose` (JWT),
`google-auth-library` (kiểm tra Google ID token), `helmet`, `express-rate-limit`. Không dùng Firebase.

## Chạy trên máy

```powershell
cd server
docker compose up -d          # PostgreSQL 17 tại 127.0.0.1:5432 (docker-compose.yml)
Copy-Item .env.example .env   # rồi điền các biến ở mục "Biến môi trường"
npm ci
npm run db:migrate            # chạy các file trong migrations/ chưa áp dụng
npm run cert                  # chỉ cần cho TLS_MODE=lan: tạo chứng chỉ tự ký trong .tls/
npm start                     # hoặc npm run dev (tự khởi động lại khi sửa code)
```

Kiểm tra: `npm run check` (HTTPS, Gemini) và `npm run check:db` (PostgreSQL).

### Hai chế độ mạng (`TLS_MODE`)

| Chế độ           | Khi nào                                                                                    | Cách hoạt động                                                                                                                                                                                                                                              |
| ---------------- | ------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `lan` (mặc định) | Laptop chạy server, điện thoại dùng chung hotspot                                          | HTTPS với chứng chỉ tự ký `npm run cert` tạo ra. Lệnh này chép chứng chỉ công khai vào `app/src/main/res/raw/notecraft_lan.pem` để app ghim. Server trả lời gói dò UDP cổng 41234 để app tự tìm. Chạy `mo-firewall.bat` một lần để mở TCP 3000 và UDP 41234 |
| `http`           | Chạy sau reverse proxy (Caddy, Nginx, Cloudflare Tunnel), kể cả khi triển khai bằng Docker | HTTP thuần; proxy lo HTTPS. Đặt `TRUST_PROXY` bằng số bước proxy để giới hạn tần suất theo IP đúng                                                                                                                                                          |

Chứng chỉ LAN có hạn 365 ngày. Không đưa khóa riêng trong `.tls/` lên Git.

## Biến môi trường

Mẫu đầy đủ kèm giải thích: [`.env.example`](.env.example). Bản cho máy chủ thật: [`infra/env/`](../infra/env/).

| Biến                                                             | Ý nghĩa                                                                                                 |
| ---------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------- |
| `DATABASE_URL`, `DB_SSL`, `DB_POOL_MAX`                          | Kết nối PostgreSQL                                                                                      |
| `JWT_SECRET`                                                     | Khóa ký phiên đăng nhập, **bí mật**, ít nhất 32 ký tự, mỗi môi trường một khóa                          |
| `ACCESS_TOKEN_TTL_SECONDS`, `REFRESH_TOKEN_TTL_DAYS`             | Thời hạn access token (mặc định 15 phút) và refresh token (30 ngày)                                     |
| `GOOGLE_CLIENT_IDS`                                              | **Web client ID** của Google (giống `google_web_client_id` trong app), không phải Android client ID     |
| `GEMINI_API_KEY`                                                 | Khóa Gemini. Để trống (và không có `GEMINI_API_KEYS`) thì AI trả lời mẫu (chế độ thử)                   |
| `GEMINI_API_KEYS`                                                | Các khóa xoay vòng, cách nhau bởi dấu phẩy, mỗi khóa một project Google                                 |
| `GEMINI_BACKUP_KEY`                                              | Khóa thay thế khi một khóa bị sai hoặc hết hạn                                                          |
| `NOTECRAFT_PRIMARY_MODEL`, `GEMINI_FALLBACK_MODEL`, `GEMINI_RPM` | Model chính, model dự phòng, số lượt/phút của từng model trên một khóa (JSON)                           |
| `TLS_MODE`, `HOST`, `PORT`, `TRUST_PROXY`                        | Chế độ mạng, địa chỉ lắng nghe, cổng, số bước proxy phía trước                                          |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASS`, `MAIL_FROM`  | Gửi mã đăng nhập qua email. Trống `SMTP_HOST` thì máy dev in mã ra console, production tắt tính năng    |
| `EMAIL_CODE_SECRET`                                              | Khóa HMAC cho mã đăng nhập, **bí mật**. Trống thì suy ra từ `JWT_SECRET`                                |
| `ADMIN_EMAILS`                                                   | Email Google được tự cấp quyền Admin khi đăng nhập app                                                  |
| `ADMIN_WEB_DIR`, `CORS_ORIGINS`                                  | Thư mục bản build Web Admin (`off` để tắt); origin được gọi API từ trình duyệt khi chạy Web Admin riêng |
| `STATS_TIMEZONE`                                                 | Múi giờ chia ngày cho thống kê (mặc định `Asia/Ho_Chi_Minh`)                                            |
| `AGENT_MAX_STEPS`                                                | Số bước tối đa của một lần chạy Agent                                                                   |
| `BACKGROUND_JOBS`, `AI_LOG_RETENTION_DAYS`                       | Tác vụ nền mỗi 6 giờ: dọn thùng rác quá 30 ngày, phiên hết hạn, nhật ký AI cũ                           |

## Lệnh npm

| Lệnh                                                     | Việc làm                                                                                                                                        |
| -------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| `npm start` / `npm run dev`                              | Chạy server / chạy và tự khởi động lại khi sửa code                                                                                             |
| `npm run db:migrate`                                     | Áp các migration mới trong `migrations/`                                                                                                        |
| `npm run cert`                                           | Tạo chứng chỉ HTTPS cho chế độ LAN                                                                                                              |
| `npm run check`, `npm run check:db`                      | Kiểm tra HTTPS + Gemini, kiểm tra PostgreSQL                                                                                                    |
| `npm run admin -- <lệnh>`                                | Quản lý Admin: `list`, `create <email> "<tên>"`, `promote`, `demote`, `password`, `unlock`, `token` (`token` bị chặn khi `NODE_ENV=production`) |
| `npm run jobs:once`                                      | Chạy tác vụ nền một lần (dùng với cron khi `BACKGROUND_JOBS=false`)                                                                             |
| `npm test`                                               | Unit test, Gemini giả lập, không cần DB                                                                                                         |
| `npm run test:db`                                        | Test tích hợp với PostgreSQL thật (đọc `DATABASE_URL`)                                                                                          |
| `npm run lint`, `npm run format:check`, `npm run format` | ESLint và Prettier                                                                                                                              |

## Đăng nhập và phân quyền

1. App lấy Google ID token bằng Credential Manager và gửi tới `POST /api/v1/auth/google`.
2. Server kiểm tra chữ ký và `audience` (phải nằm trong `GOOGLE_CLIENT_IDS`), lưu người dùng với uid `google:<sub>`,
   rồi cấp **access token** (JWT, 15 phút) và **refresh token** (xoay vòng sau mỗi lần làm mới).
3. Hoặc đăng nhập bằng email: `POST /api/v1/auth/email/start` gửi mã 6 số, `POST /api/v1/auth/email/verify` đổi mã
   lấy phiên. Tài khoản mới có uid `email:<uuid>`. Cùng một email (không phân biệt hoa thường) thì Google và mã email
   vào chung một tài khoản, theo cả hai thứ tự (bảng `user_identities`).
4. Mọi API dữ liệu nhận `Authorization: Bearer <access token>`. Tài khoản bị khóa nhận `403 ACCOUNT_LOCKED`.
5. Web Admin đăng nhập bằng email + mật khẩu qua `POST /api/v1/auth/admin-login`, chỉ dành cho `role = admin` đã đặt
   mật khẩu. Sai 5 lần/email hoặc 20 lần/IP trong 15 phút thì bị chặn tạm.

## Gửi mã đăng nhập bằng Gmail

1. Dùng một tài khoản Gmail riêng của nhóm, bật **Xác minh 2 bước**.
2. Tạo **App Password** tại <https://myaccount.google.com/apppasswords> (16 ký tự).
3. Điền vào `.env` (máy dev) hoặc `infra/env/api.env` (EC2):
   `SMTP_HOST=smtp.gmail.com`, `SMTP_PORT=587`, `SMTP_USER=<gmail>`, `SMTP_PASS=<App Password>`,
   `MAIL_FROM="NoteCraft <gmail>"`.
4. Khởi động lại server. Log có dòng `[OK] Gửi email qua smtp.gmail.com:587` là đã kết nối được.

Gmail cho gửi khoảng 500 thư/ngày. Thư có thể vào mục Spam ở vài lần đầu.

## API

Mọi API nằm dưới `/api/v1`, trừ các đường dẫn kiểm tra sống.

| Nhóm              | Endpoint                                                                                                                                                                           | Tài liệu                                                            |
| ----------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------- |
| Kiểm tra sống     | `GET /health` (DB), `GET /api/health` (Gemini), `GET /api/ping`                                                                                                                    | [thiet-ke-api.md §8](../docs/thiet-ke-api.md)                       |
| Đăng nhập & hồ sơ | `POST /auth/google`, `/auth/email/start`, `/auth/email/verify`, `/auth/refresh`, `/auth/logout`, `/auth/admin-login`; `GET, PATCH /users/me`                                       | [§1](../docs/thiet-ke-api.md)                                       |
| Đồng bộ           | `POST /sync`: gửi thay đổi `dirty`, nhận thay đổi sau `cursor`                                                                                                                     | [§2](../docs/thiet-ke-api.md)                                       |
| Thư mục           | `GET, POST /folders`; `PATCH, DELETE /folders/:folderId`                                                                                                                           | [§3](../docs/thiet-ke-api.md)                                       |
| Ghi chú           | `GET, POST /notes`; `GET, PATCH, DELETE /notes/:noteId`                                                                                                                            | [§4](../docs/thiet-ke-api.md)                                       |
| Thùng rác         | `GET, DELETE /trash/notes`; `POST /trash/notes/:noteId/restore`; `DELETE /trash/notes/:noteId`                                                                                     | [§5](../docs/thiet-ke-api.md)                                       |
| Ảnh, ghi âm       | `PUT, GET, DELETE /photos/:name`, `/audio/:name`                                                                                                                                   | [§6](../docs/thiet-ke-api.md)                                       |
| Chia sẻ           | `GET, PUT /notes/:noteId/shares`; `DELETE /notes/:noteId/shares/:userUid`                                                                                                          |                                                                     |
| AI                | `POST /ai/chat`, `/ai/summarize`, `/ai/explain`, `/ai/check`                                                                                                                       | [§7](../docs/thiet-ke-api.md)                                       |
| Agent @Skill      | `POST /ai/agent/run`, `GET /ai/skills`                                                                                                                                             | [api-phong-nhom-va-admin.md §4](../docs/api-phong-nhom-va-admin.md) |
| Agent nhiều bước  | `POST, GET /agent/runs`, `GET /agent/runs/:id/events`, `GET, PATCH /agent/outputs`, `GET /agent/assigned`                                                                          | [thiet-ke-subagent.md](../docs/thiet-ke-subagent.md)                |
| Phòng nhóm        | `/spaces`, `/spaces/join`, `/spaces/:spaceId/...`, `/sessions/:sessionId/...` (Bản tổng hợp, sổ ghi chép), `/posts/:postId/...` (bình chọn, bình luận, sao về sổ), `POST /reports` | [api-phong-nhom-va-admin.md §3](../docs/api-phong-nhom-va-admin.md) |
| Quản trị          | `/admin/*`: thống kê, người dùng, phòng, báo cáo, dung lượng, AI, @Skill, nhật ký                                                                                                  | [api-phong-nhom-va-admin.md §5](../docs/api-phong-nhom-va-admin.md) |

### Đồng bộ và xung đột

- Mỗi lượt `POST /sync`, app gửi tối đa 100 dòng `dirty` (thư mục trước, ghi chú sau) kèm `baseVersion`, và nhận mọi thay đổi
  có `server_seq > cursor`. Toàn bộ lượt chạy trong một transaction, có khóa theo tài khoản.
- Ghi chú sửa từ bản cũ hơn bản trên server: server giữ bản của nó và lưu bản của máy thành ghi chú mới
  "(bản xung đột)". Sửa thắng xóa. Gửi lại cùng nội dung (mạng rớt) không tạo bản sao.
- Thư mục: bản ghi đến sau thắng.

### Định dạng lỗi

Lỗi trả theo RFC 9457 (`type`, `title`, `status`, `detail`) kèm `code`, `error` (câu hiển thị cho người dùng, app đọc
trường này) và `requestId` để đối chiếu log. Danh sách mã lỗi: [thiet-ke-api.md §8](../docs/thiet-ke-api.md) và
[api-phong-nhom-va-admin.md §6](../docs/api-phong-nhom-va-admin.md).

### Giới hạn

Giới hạn tần suất theo IP và theo tài khoản, cấu hình trong [`src/config/limits.js`](src/config/limits.js). Bộ đếm
nằm trong bộ nhớ tiến trình: **chỉ chạy một bản server**, hoặc chuyển sang kho đếm dùng chung (Redis) trước khi chạy
nhiều bản.

## Cấu trúc thư mục

| Đường dẫn                         | Nội dung                                                                           |
| --------------------------------- | ---------------------------------------------------------------------------------- |
| `src/index.js`, `src/app.js`      | Khởi động server, gắn middleware và route                                          |
| `src/config/`                     | Đọc biến môi trường (Zod), kết nối DB, giới hạn tần suất                           |
| `src/auth/`                       | Kiểm tra Google ID token, JWT, băm mật khẩu Admin                                  |
| `src/middleware/`                 | Xác thực, phân quyền Admin, CORS, kiểm tra dữ liệu, xử lý lỗi                      |
| `src/routes/`                     | Định nghĩa endpoint theo nhóm                                                      |
| `src/schemas/`                    | Schema Zod cho body, query, params                                                 |
| `src/services/`                   | Nghiệp vụ: đồng bộ, ghi chú, chia sẻ, phòng nhóm, quản trị, hạn mức AI, tác vụ nền |
| `src/agents/`                     | Agent: định nghĩa (`definitions/`), công cụ, bộ chạy nhiều bước                    |
| `src/gemini.js`                   | Gọi Gemini: model dự phòng, giới hạn RPM, thời gian chờ                            |
| `src/discovery.js`                | Trả lời gói dò UDP ở chế độ LAN                                                    |
| `migrations/`                     | File SQL đánh số, chạy theo thứ tự tên bởi `scripts/migrate.js`                    |
| `scripts/`                        | Migration, quản lý Admin, kiểm tra, tạo chứng chỉ, tác vụ nền                      |
| `test/unit/`, `test/integration/` | Unit test và test tích hợp với PostgreSQL                                          |

## Triển khai

Máy chủ thật dùng Docker Compose (PostgreSQL + API/Web Admin + Caddy HTTPS): xem [infra/README.md](../infra/README.md).

# NoteCraft

Ứng dụng ghi chú học tập trên Android, hoạt động **offline-first**: ghi chú Markdown kèm công thức LaTeX, ảnh và ghi âm,
nhận dạng công thức bằng mô hình chạy trên máy, nhắc ôn tập, chia sẻ ghi chú, phòng học nhóm và trợ lý AI (Gemini).
Đồ án môn Phát triển ứng dụng trên thiết bị di động (NT118).

Repo gồm ba phần chạy cùng nhau:

| Thư mục | Thành phần | Công nghệ |
|---|---|---|
| [`app/`](app/) | Ứng dụng Android | Kotlin, Jetpack Compose (Material 3), Room, WorkManager, Retrofit/OkHttp, CameraX, LiteRT |
| [`server/`](server/README.md) | REST API, đồng bộ dữ liệu, cổng gọi Gemini, Agent | Node.js 22, Express 5, PostgreSQL 17, Zod |
| [`web-admin/`](web-admin/README.md) | Trang quản trị | React 19, Vite, TypeScript |
| [`infra/`](infra/README.md) | Triển khai lên máy chủ thật | Docker Compose, Caddy (HTTPS tự động) |
| [`docs/`](docs/) | Thiết kế API và kiến trúc Agent | Markdown |

## Kiến trúc

```
                         HTTPS
Android app ──────────────────────────┐
(Room là nguồn dữ liệu chính,         │      ┌──────────── máy chủ ─────────────┐
 WorkManager đồng bộ nền)             ├────► │ Caddy ─► Express (server/)        │
                                      │      │           ├─ /api/v1/*  REST     │──► PostgreSQL
Web Admin (trình duyệt) ──────────────┘      │           ├─ /admin/    Web Admin│
                                             │           └─ Gemini API (khóa chỉ │──► Google Gemini
                                             │              nằm trên server)     │
                                             └───────────────────────────────────┘
Đăng nhập: app lấy Google ID token (Credential Manager) → server kiểm tra → server cấp JWT riêng của NoteCraft.
```

- **Offline-first:** mọi màn hình đọc từ Room. Ghi chú được ghi vào Room trước, đánh dấu `dirty`, rồi `SyncWorker`
  gửi lên `POST /api/v1/sync` khi có mạng. Server giải quyết xung đột theo `version`: không ghi đè, mà lưu bản của máy
  thành "bản xung đột". Chi tiết: [docs/thiet-ke-api.md](docs/thiet-ke-api.md#2-đồng-bộ-offline-first).
- **Không dùng Firebase:** đăng nhập Google được server tự kiểm tra; dữ liệu nằm trong PostgreSQL của nhóm.
- **Hai chế độ kết nối:** máy chủ công khai theo tên miền (chứng chỉ CA thông thường), hoặc laptop trong cùng hotspot
  (IP, chứng chỉ tự ký được ghim trong app và tự dò bằng UDP).

## Tính năng

### Ứng dụng Android

| Nhóm | Tính năng |
|---|---|
| Ghi chú | Markdown + LaTeX (`$$...$$`), sơ đồ Mermaid, chế độ đọc, mục lục, hoàn tác/làm lại, ghim, thư mục có màu, tìm kiếm, nhập file `.md`, thùng rác tự dọn sau 30 ngày |
| Đa phương tiện | Chụp/chèn ảnh, ghi âm, nhập bằng giọng nói |
| Công thức | Chụp ảnh hoặc viết tay công thức → LaTeX bằng mô hình encoder/decoder chạy **trên máy** (LiteRT), không cần mạng |
| Ôn tập | Đặt lịch nhắc ôn, thông báo nhắc, widget màn hình chính hiển thị ghi chú cần ôn |
| Tài khoản & đồng bộ | Đăng nhập Google hoặc dùng không cần tài khoản; ghi chú khách được gộp vào tài khoản khi đăng nhập; đồng bộ nhiều thiết bị, ảnh và ghi âm |
| Chia sẻ | Chia sẻ ghi chú cho người khác với quyền xem hoặc sửa |
| Phòng nhóm | Tạo phòng, vào phòng bằng mã; buổi học/cuộc họp; thả thẻ ghi chú, bình chọn, hỏi đáp; Bản tổng hợp chuẩn do host chốt; sổ ghi chép cá nhân gắn với buổi; sao thẻ về sổ riêng; báo cáo vi phạm |
| Trợ lý AI | Hỏi đáp kèm ngữ cảnh ghi chú, tóm tắt, giải thích và kiểm tra công thức; Agent (điều phối, học tập, kiểm tra, thư ký, tổng hợp buổi) đề xuất thay đổi để người dùng duyệt |

### Server API (`/api/v1`)

| Nhóm | Endpoint chính |
|---|---|
| Đăng nhập & hồ sơ | `POST /auth/google`, `/auth/refresh`, `/auth/logout`, `/auth/admin-login`; `GET, PATCH /users/me` |
| Đồng bộ | `POST /sync`; `PUT, GET, DELETE /photos/:name`, `/audio/:name` |
| Ghi chú & thư mục | `/notes`, `/notes/:noteId`, `/folders`, `/trash/notes` |
| Chia sẻ | `GET, PUT /notes/:noteId/shares`, `DELETE /notes/:noteId/shares/:userUid` |
| Phòng nhóm | `/spaces`, `/spaces/join`, `/sessions/:sessionId`, `/sessions/:sessionId/master`, `/posts/:postId/...`, `/reports` |
| AI | `POST /ai/chat`, `/ai/summarize`, `/ai/explain`, `/ai/check`; `POST /ai/agent/run`, `GET /ai/skills` |
| Agent nhiều bước | `/agent/runs`, `/agent/outputs`, `/agent/assigned` |
| Quản trị | `/admin/*` (chỉ tài khoản `role = admin`) |
| Kiểm tra sống | `GET /health` (DB), `GET /api/health` (Gemini), `GET /api/ping` |

Đặc tả đầy đủ: [docs/thiet-ke-api.md](docs/thiet-ke-api.md) (đăng nhập, đồng bộ, ghi chú, ảnh, AI, lỗi) và
[docs/api-phong-nhom-va-admin.md](docs/api-phong-nhom-va-admin.md) (phòng nhóm, Agent, Web Admin). Kiến trúc Agent:
[docs/thiet-ke-subagent.md](docs/thiet-ke-subagent.md).

### Web Admin (`/admin/`)

Tổng quan (KPI, biểu đồ theo ngày) · Người dùng (tìm, phân quyền, khóa, đăng xuất mọi thiết bị) · Phòng nhóm (khóa,
lưu trữ) · Báo cáo vi phạm (gỡ nội dung, khóa phòng) · Dung lượng (dọn ảnh mồ côi, dọn thùng rác) · Giám sát AI
(lượt gọi, lỗi, hạn mức Gemini) · Kho @Skill · Nhật ký quản trị. Đăng nhập bằng email + mật khẩu. Xem
[web-admin/README.md](web-admin/README.md).

## Bắt đầu nhanh

### 1. Chạy app Android

1. Cài Android Studio, mở thư mục gốc repo, bấm **Sync Project with Gradle Files** rồi **Run**.
2. App dùng máy chủ đặt trong [`gradle.properties`](gradle.properties):
   ```properties
   notecraft.serverUrl=https://notecraft-nhom31.duckdns.org
   ```
   Để trống thì app tìm máy chủ trên laptop qua hotspot (mục 2). Muốn dùng máy chủ khác chỉ trên máy mình, đặt dòng này
   trong `%USERPROFILE%\.gradle\gradle.properties`. Trong app vẫn đổi được ở **Tài khoản → Máy chủ AI**.
3. Ở màn hình đăng nhập, chọn **Đăng nhập với Google** hoặc **Dùng không cần tài khoản** (ghi chú chỉ lưu trên máy).

Yêu cầu: JDK 17, `minSdk 26`, `targetSdk 36`.

**Đăng nhập Google** cần cấu hình trong Google Cloud Console (cùng một project):
- *Web client ID*: điền vào `google_web_client_id` trong `app/src/main/res/values/strings.xml` **và** biến
  `GOOGLE_CLIENT_IDS` của server.
- *Android client* cho package `com.example.notecraft` với **SHA-1 của từng khóa ký** (khóa debug của mỗi thành viên,
  khóa release). Lấy SHA-1 bằng `.\gradlew.bat signingReport`.
- OAuth consent screen ở chế độ *Testing* thì chỉ tài khoản có trong *Test users* đăng nhập được.

### 2. Chạy server trên máy (phát triển)

Cần Node.js 22+ và Docker (cho PostgreSQL).

```powershell
cd server
docker compose up -d          # PostgreSQL 17 ở 127.0.0.1:5432
Copy-Item .env.example .env   # điền JWT_SECRET, GEMINI_API_KEY
npm ci
npm run db:migrate
npm run cert                  # chứng chỉ HTTPS cho chế độ LAN (cần OpenSSL, có sẵn trong Git for Windows)
npm start
```

Không điền `GEMINI_API_KEY` thì server chạy **chế độ thử** (AI trả lời mẫu). Để điện thoại gọi được laptop: bật
Mobile Hotspot trên laptop, chạy `server\mo-firewall.bat` một lần, rồi để app tự tìm. Chi tiết, biến môi trường và lệnh
quản trị: [server/README.md](server/README.md).

### 3. Chạy Web Admin

```powershell
cd web-admin
npm ci
npm run build                 # server tự phục vụ web-admin/dist tại /admin/
cd ..\server
npm run admin -- create email@cua-ban "Tên hiển thị"
```

### 4. Triển khai lên máy chủ thật

Một máy chủ (ví dụ AWS EC2) chạy Docker Compose gồm PostgreSQL, API + Web Admin và Caddy (HTTPS Let's Encrypt).
Làm theo [infra/README.md](infra/README.md). Cập nhật bản mới trên máy chủ:

```bash
cd ~/NT118 && git pull origin main
docker compose -f infra/docker-compose.prod.yml --env-file infra/env/compose.env up -d --build
```

## Kiểm thử

| Phần | Lệnh |
|---|---|
| App: unit test | `.\gradlew.bat testDebugUnitTest` |
| App: test trên thiết bị (Room, đồng bộ, thùng rác, widget…) | `.\gradlew.bat connectedDebugAndroidTest` |
| Server: unit test (Gemini giả lập) | `cd server; npm test` |
| Server: tích hợp với PostgreSQL | `cd server; npm run test:db` |
| Server: lint, định dạng | `npm run lint`, `npm run format:check` |
| Web Admin | `cd web-admin; npm run typecheck; npm run build` |

GitHub Actions chạy tự động khi có pull request: [`android-ci.yml`](.github/workflows/android-ci.yml) và
[`server-ci.yml`](.github/workflows/server-ci.yml) (server test với PostgreSQL tạm).

Bài kiểm tra đồng bộ qua server thật mặc định được bỏ qua. Khi thiết bị đã đăng nhập và đã cài cả hai APK debug:
`adb shell am instrument -w -e live true -e class com.example.notecraft.SyncIntegrationTest com.example.notecraft.test/androidx.test.runner.AndroidJUnitRunner`.

## Cấu trúc mã nguồn app

Gói `app/src/main/java/com/example/notecraft/`:

| Thư mục | Nội dung |
|---|---|
| `data/local` | Room: `NoteEntity`, `FolderEntity`, `NoteDao`, `AppDatabase` (schema trong `app/schemas/`) |
| `data/*Repository.kt` | Nơi duy nhất ViewModel đọc/ghi dữ liệu: ghi chú, thư mục, chia sẻ, phòng nhóm, Agent |
| `data/auth` | Đăng nhập Google bằng Credential Manager, lưu phiên NoteCraft |
| `data/remote` | Retrofit/OkHttp gọi server, chọn máy chủ (tên miền, hotspot, dò UDP) |
| `data/sync` | Đồng bộ Room ↔ server, `SyncWorker`, sao lưu ảnh và ghi âm |
| `reminder` | Nhắc ôn tập bằng WorkManager + thông báo |
| `ai` | Nhận dạng công thức: CameraX, bảng viết tay, tiền xử lý OpenCV, mô hình LiteRT |
| `ui/notes`, `ui/editor`, `ui/login`, `ui/account`, `ui/chat`, `ui/spaces`, `ui/agent` | Màn hình Compose + ViewModel |
| `ui/components` | Thành phần dùng chung: Markdown + LaTeX, trạng thái trống, biểu tượng |
| `widget` | Widget ôn tập trên màn hình chính |
| `AppContainer.kt` | Tạo và giữ các đối tượng dùng chung (thay cho Hilt) |

## Cú pháp trong ghi chú

- Markdown: `# tiêu đề`, `**đậm**`, `*nghiêng*`, `- danh sách`, `- [ ] việc cần làm`, `> trích dẫn`, `` `code` ``, bảng.
- Công thức trong dòng: `Diện tích $$S = \pi r^2$$`.
- Công thức riêng một khối: dòng `$$`, dòng công thức, dòng `$$`.
- Sơ đồ: khối ` ```mermaid `.

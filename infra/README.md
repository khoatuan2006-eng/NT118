# Hạ tầng triển khai NoteCraft (bộ khung)

Thư mục này là **điểm xuất phát** để đưa server + Web Admin lên môi trường thật. Mọi chỗ cần bạn quyết định đều
được đánh dấu `TODO(infra)`. Tìm nhanh:

```powershell
git grep -n "TODO(infra)"
```

| File                                  | Vai trò                                                                       |
| ------------------------------------- | ----------------------------------------------------------------------------- |
| `docker/Dockerfile`                   | Ảnh nhiều bước: build Web Admin (Vite) → cài thư viện server → ảnh chạy gọn   |
| `docker/Dockerfile.dockerignore`      | Chỉ gửi `server/` và `web-admin/` vào build, chặn `.env`, khóa TLS, `node_modules` |
| `docker-compose.prod.yml`             | PostgreSQL + migrate (chạy một lần) + api + Caddy (HTTPS tự động)             |
| `caddy/Caddyfile`                     | Reverse proxy, HSTS, chuyển `/` → `/admin/`                                   |
| `env/*.env.example`                   | Mẫu biến môi trường; chép thành `*.env` (không commit)                        |

## Kiến trúc mặc định

```
Android app ─┐                ┌──────────── máy chủ (VPS) ─────────────┐
             ├─ HTTPS ─► Caddy ─► api:3000 (Express)  ──► db (PostgreSQL) │
Web Admin  ──┘   :443        │    ├─ /api/v1/*   REST cho app           │
(trình duyệt)                │    ├─ /api/v1/admin/*  chỉ role=admin    │
                             │    └─ /admin/     Web Admin (file tĩnh)  │
                             └─────────────────────────────────────────┘
```

Web Admin được server phục vụ **cùng origin** nên không cần CORS, cookie bên thứ ba hay tên miền riêng.

## Chạy thử bộ khung

```powershell
Copy-Item infra/env/api.env.example infra/env/api.env
Copy-Item infra/env/db.env.example infra/env/db.env
Copy-Item infra/env/compose.env.example infra/env/compose.env
# điền JWT_SECRET, mật khẩu DB, GOOGLE_CLIENT_IDS (app Android), NOTECRAFT_DOMAIN…
docker compose -f infra/docker-compose.prod.yml --env-file infra/env/compose.env up -d --build
docker compose -f infra/docker-compose.prod.yml --env-file infra/env/compose.env logs -f api
```

Tạo Admin đầu tiên cho Web Admin (đăng nhập bằng email + mật khẩu; lệnh hỏi mật khẩu 2 lần, không hiện trên màn hình):

```powershell
docker compose -f infra/docker-compose.prod.yml --env-file infra/env/compose.env exec api node scripts/admin.js create email@cua-ban "Tên hiển thị"
```

Nếu người đó đã có tài khoản app thì dùng `promote email@cua-ban` rồi `password email@cua-ban` thay cho `create`.

## Checklist TODO(infra)

**Bắt buộc trước khi mở cho người dùng**

- [ ] **Tên miền & TLS**: trỏ DNS về máy chủ, mở cổng 80/443, đặt `NOTECRAFT_DOMAIN`, `ACME_EMAIL`. Nếu đã có
      proxy/CDN khác (Nginx, Cloudflare Tunnel, load balancer), bỏ service `caddy` và chỉnh `TRUST_PROXY` đúng
      số bước proxy (sai số này làm giới hạn tần suất theo IP đếm nhầm).
- [ ] **Bí mật**: `JWT_SECRET` mới cho từng môi trường, mật khẩu DB mạnh, `GEMINI_API_KEY`. Không commit
      `infra/env/*.env` — thêm dòng `infra/env/*.env` vào `.gitignore` gốc. Cân nhắc kho bí mật của nền tảng.
- [ ] **Admin đầu tiên**: `scripts/admin.js create <email>` (hoặc `promote` + `password`). Web Admin đăng nhập bằng
      email + mật khẩu, không cần Google OAuth cho web. Lưu ý: email trong `ADMIN_EMAILS` được cấp lại quyền ở mỗi
      lần đăng nhập app, muốn thu quyền hẳn thì xóa khỏi biến này rồi `demote` (lệnh xóa luôn mật khẩu Web Admin).
- [ ] **Chống dò mật khẩu nhiều bản server**: bộ đếm đăng nhập sai (`server/src/services/login-throttle.js`) nằm
      trong bộ nhớ. Chạy nhiều bản API thì chuyển sang Redis / PostgreSQL. Có thể thêm giới hạn ở Caddy cho
      `/api/v1/auth/admin-login` hoặc chỉ mở `/admin/` qua VPN / danh sách IP.
- [ ] **Sao lưu PostgreSQL**: ảnh nằm trong DB (BYTEA) nên bản sao lưu chứa cả ảnh. Ví dụ cron hằng ngày:
      `docker compose ... exec -T db pg_dump -U notecraft -Fc notecraft > backup-$(date +%F).dump`, đẩy lên kho
      ngoài máy chủ và thử khôi phục định kỳ. DB managed thì bật PITR của nhà cung cấp.

**Khi mở rộng**

- [ ] **PostgreSQL managed**: xóa service `db`, đặt `DATABASE_URL` của nhà cung cấp và `DB_SSL=true`.
- [ ] **Nhiều bản api**: (1) `BACKGROUND_JOBS=false` + bật service `jobs` hoặc cron chạy `node scripts/run-jobs.js`
      (có khóa advisory nên chạy trùng cũng an toàn); (2) kho đếm rate-limit dùng chung (Redis) thay bộ nhớ trong
      tiến trình ở `server/src/middleware/access.js`; (3) trạng thái khóa tài khoản được nhớ 30 giây mỗi bản
      (`server/src/services/accounts.js`) — chấp nhận độ trễ này hoặc phát sự kiện qua `LISTEN/NOTIFY`.
- [ ] **Ảnh lớn dần**: theo dõi trang *Dung lượng* của Web Admin; khi DB phình to, chuyển ảnh sang object storage
      (S3/R2/GCS) — điểm thay là `server/src/routes/sync.routes.js` (tải/đọc ảnh) và truy vấn bảng `photos`.
- [ ] **Web Admin trên CDN riêng** (tùy chọn): build với `VITE_API_BASE_URL=https://api.<tên miền>`, đặt
      `CORS_ORIGINS=https://admin.<tên miền>` và `ADMIN_WEB_DIR=off` cho server. Khi đó CDN phải gửi CSP tương
      đương `server/src/routes/admin-web.js`.

**Vận hành**

- [ ] **Giám sát**: kiểm tra `GET /health` (DB) và `GET /api/health` (Gemini) từ dịch vụ uptime; gom log JSON
      (stdout của api và Caddy) về nơi lưu trữ; cảnh báo khi trang *Giám sát AI* có tỉ lệ 429/504 tăng.
- [ ] **CI/CD**: build ảnh, gắn tag theo commit (`NOTECRAFT_TAG`), chạy `npm test` + `npm run test:db` với
      PostgreSQL tạm trước khi deploy; migration chạy tự động qua service `migrate`.
- [ ] **Giới hạn truy cập Web Admin ở tầng mạng** (tùy chọn): mẫu chặn theo IP có sẵn trong `caddy/Caddyfile`.

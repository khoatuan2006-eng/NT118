# NoteCraft Web Admin

Trang quản trị cho NoteCraft: thống kê, người dùng, phòng nhóm, kiểm duyệt báo cáo, dung lượng, giám sát AI, kho
@Skill và nhật ký quản trị. React 19 + Vite + TypeScript, CSS thuần, biểu đồ SVG tự vẽ (không thư viện ngoài).
API dùng: [docs/api-phong-nhom-va-admin.md](../docs/api-phong-nhom-va-admin.md).

## Chạy cùng server (khuyến nghị)

```powershell
cd web-admin
npm ci
npm run build
```

Server NoteCraft tự phục vụ thư mục `web-admin/dist` tại `https://<máy chủ>:3000/admin/` (đổi bằng `ADMIN_WEB_DIR`).
Cùng origin với API nên không cần CORS.

## Chạy khi phát triển giao diện

```powershell
cd web-admin
npm run dev
```

Mở http://localhost:5173. Vite chuyển tiếp `/api` tới server (`VITE_DEV_API_TARGET`, mặc định `https://localhost:3000`
cho `TLS_MODE=lan`). Đổi cấu hình bằng file `.env.local` (mẫu: `.env.example`).

## Đăng nhập

- **Email + mật khẩu** (không dùng Google): trong `server/` chạy `npm run admin -- create <email>` để tạo Admin mới,
  hoặc `npm run admin -- promote <email>` rồi `npm run admin -- password <email>` cho tài khoản app đã có. Mật khẩu
  tối thiểu 10 ký tự; sai 5 lần trong 15 phút thì email bị chặn tạm.
- **Token (khi phát triển)**: trong `server/` chạy `npm run admin -- token <email>` rồi dán refresh token vào ô
  "Đăng nhập bằng token". Lệnh bị chặn khi `NODE_ENV=production`.

Access token chỉ nằm trong bộ nhớ; refresh token lưu ở `localStorage` và xoay vòng sau mỗi lần làm mới (các tab dùng
Web Locks để không làm mới chồng nhau). Đăng xuất ở một tab thì mọi tab cùng đăng xuất.

## Cấu trúc

| Đường dẫn          | Nội dung                                                                 |
| ------------------ | ------------------------------------------------------------------------ |
| `src/api.ts`       | Gọi API, tự làm mới phiên, đăng xuất khi bị khóa / mất quyền             |
| `src/auth.tsx`     | Trạng thái đăng nhập, kiểm tra quyền qua `GET /api/v1/admin/me`          |
| `src/charts.tsx`   | Biểu đồ đường (crosshair, tooltip, bàn phím, chế độ bảng), thanh xếp hạng, thanh đo |
| `src/ui.tsx`       | Thẻ, KPI, nút, hộp thoại xác nhận, thông báo                              |
| `src/pages/*`      | Một file cho mỗi trang                                                    |
| `src/styles.css`   | Bảng màu sáng/tối (theo hệ thống hoặc chọn tay ở góc dưới thanh bên)      |

Nội dung người dùng (thẻ bị báo cáo, mô tả phòng…) luôn hiển thị dạng chữ thuần, không render HTML/Markdown.

## Kiểm tra

```powershell
npm run typecheck
npm run build
```

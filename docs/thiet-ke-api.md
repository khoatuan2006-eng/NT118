# NoteCraft — Thiết kế API server

Server: Node.js + Express 5, chạy trên laptop trong cùng mạng LAN (hotspot) với điện thoại, dữ liệu trong PostgreSQL.
Tài liệu này mô tả đúng những gì code đang làm (`server/src/app.js`, `server/src/routes/*`).
Phòng nhóm, Agent và Web Admin (`/api/v1/spaces`, `/api/v1/ai/agent/run`, `/api/v1/admin/*`): xem [api-phong-nhom-va-admin.md](api-phong-nhom-va-admin.md).

## 0. Nguyên tắc chung

**App là offline-first.** Giao diện luôn đọc và ghi vào Room trên điện thoại, rồi đồng bộ qua `POST /api/v1/sync` (mục 2). Server làm 4 việc:

1. Xác thực người dùng và cấp phiên đăng nhập.
2. Nhận và trả các thay đổi để đồng bộ giữa nhiều máy.
3. Cung cấp **API REST** cho thư mục, ghi chú, thùng rác (mục 3–5) để dùng từ Postman, bản web hoặc công cụ khác.
4. Giữ khóa Gemini và chuyển tiếp các yêu cầu AI.

**REST và sync dùng chung một dữ liệu và một quy tắc version.** Mỗi lần ghi qua REST cũng tăng `version` và cấp `server_seq` mới, trong cùng khóa theo tài khoản với `/sync`. Nhờ vậy sửa qua REST thì điện thoại nhận được ở lần sync kế tiếp, và ngược lại.

**Áp dụng cho mọi API:**

| Mục | Cách làm |
|---|---|
| Kết nối | Chỉ HTTPS (app cấm HTTP thường). App tin chứng chỉ LAN đóng gói sẵn trong `res/raw/notecraft_lan` (`network_security_config.xml`), nên không cần chứng chỉ từ nhà cung cấp công khai |
| Xác thực | `Authorization: Bearer <accessToken>` (JWT 15 phút). Server lấy `uid` từ token, mọi truy vấn đều lọc theo `uid`, client không bao giờ gửi `uid` |
| Kiểm tra dữ liệu | Mọi body được kiểm tra bằng Zod (`server/src/schemas`). Trường lạ hoặc sai kiểu → `400 VALIDATION_ERROR` |
| Giới hạn tần suất | Theo IP và theo tài khoản (`server/src/config/limits.js`). Vượt → `429 RATE_LIMIT` |
| Header | `X-Request-Id` cho mỗi request để tra log; `Cache-Control: no-store` (trừ ảnh); Helmet |
| Lỗi | Một định dạng chung theo RFC 9457 (xem mục 8) |

## 1. Đăng nhập và hồ sơ

Đăng nhập không dùng Firebase. Có hai cách, cả hai đều cấp phiên **của riêng NoteCraft**:

- **Google:** app lấy **Google ID token** bằng Credential Manager rồi gửi cho server. Server xác minh token với khóa công khai của Google.
- **Mã email:** app gửi email, server gửi mã 6 số tới hộp thư, app gửi lại mã để đổi lấy phiên. Không có mật khẩu.

**Một email là một tài khoản.** Email được so khớp không phân biệt hoa thường (`users.email_key = lower(trim(email))`), còn `users.email` giữ đúng cách người dùng gõ. Không chuẩn hóa dấu chấm hay phần `+...` của Gmail. Đăng nhập Google và đăng nhập bằng mã với cùng email vào chung một tài khoản, theo cả hai thứ tự:

- Google trước, mã sau: mã đúng thì vào tài khoản `google:<sub>` có cùng email.
- Mã trước, Google sau: Google tìm identity theo mã `sub`; chưa có thì tìm tài khoản có cùng email (chỉ khi Google báo `email_verified`) và gắn thêm Google vào đó. `uid` của tài khoản không đổi, tên người dùng đã tự đặt được giữ.

Các cách đăng nhập của một tài khoản nằm ở bảng `user_identities (provider, subject, uid)`: Google ghi theo mã `sub` (không đổi khi đổi email Google), email ghi theo `email_key`.

| Method + đường dẫn | Dùng để làm gì |
|---|---|
| `POST /api/v1/auth/google` | Body `{ idToken, deviceName? }`. Server kiểm tra token (`verifyIdToken`, đúng client ID, email đã xác minh), tạo hoặc cập nhật dòng `users`, rồi trả `{ accessToken, accessExpiresAt, refreshToken, refreshExpiresAt, user, latestSyncSeq }`. `latestSyncSeq` cho app biết trên server đã có dữ liệu hay chưa |
| `POST /api/v1/auth/email/start` | Body `{ email }`. Gửi mã 6 số tới email (dùng chung cho đăng ký và đăng nhập), trả `{ resendAfterSec: 60, expiresInSec: 600 }`. Kết quả như nhau dù email đã có tài khoản hay chưa. Mã cũ chưa dùng bị vô hiệu. Xin mã trong vòng 60 giây, quá 5 mã/giờ cho một email hoặc 30 mã/giờ cho một IP → `429 EMAIL_CODE_THROTTLED` kèm `retryAfterSec` và header `Retry-After`. Gửi email lỗi → `503 EMAIL_SEND_FAILED` (xin lại được ngay) |
| `POST /api/v1/auth/email/verify` | Body `{ email, code, deviceName? }`. Mã đúng thì trả giống `/auth/google`, thêm `isNewUser` (tài khoản vừa tạo, app mở phần làm quen). Mã chỉ dùng được một lần, sống 10 phút. Lỗi: `400 CODE_INVALID` kèm `attemptsLeft`, `400 CODE_LOCKED` (sai 5 lần, phải xin mã mới), `400 CODE_EXPIRED` (hết hạn, đã dùng hoặc đã có mã mới hơn), `403 ACCOUNT_LOCKED`, `403 ADMIN_EMAIL_LOGIN` (tài khoản quản trị phải dùng Google hoặc mật khẩu Web Admin) |
| `POST /api/v1/auth/refresh` | Body `{ refreshToken }`. Cấp access token mới và **xoay vòng** refresh token: token cũ bị vô hiệu ngay. Token sai hoặc hết hạn → `401 INVALID_REFRESH`. Một token **đã dùng rồi** bị gửi lại (dấu hiệu bị đánh cắp) → `401 REFRESH_REUSED` và server thu hồi **mọi phiên** của tài khoản. Cả hai trường hợp app đều quay về màn hình đăng nhập |
| `POST /api/v1/auth/logout` | Body `{ "allDevices": false }`. Thu hồi phiên hiện tại; `true` thì thu hồi mọi thiết bị. Trả `204 No Content` |
| `GET /api/v1/users/me` | Hồ sơ kèm thống kê `stats: { activeNotes, trashedNotes, folders }` và các cách đăng nhập `providers` (vd. `["email", "google"]`) cho màn hình Cá nhân. `user` trong phản hồi đăng nhập cũng có `providers` |
| `PATCH /api/v1/users/me` | Body `{ displayName }`. Đổi tên hiển thị. Lần đăng nhập sau **không** bị Google ghi đè tên đã tự đặt |

Lỗi riêng: `401 INVALID_GOOGLE_TOKEN`, `403 EMAIL_UNVERIFIED`, `503 AUTH_UNAVAILABLE` (server không liên lạc được Google để lấy khóa), `503 EMAIL_UNAVAILABLE` (production chưa cấu hình `SMTP_HOST`).

**Mã đăng nhập được bảo vệ thế nào?** Server chỉ lưu HMAC-SHA256 của mã (khóa `EMAIL_CODE_SECRET`), so sánh bằng `timingSafeEqual`. Kiểm tra và đánh dấu "đã dùng" chạy trong một transaction có khóa theo email, nên hai request gửi cùng lúc một mã đúng chỉ một bên đăng nhập được. Mỗi mã cho sai tối đa 5 lần, mỗi email tối đa 5 mã/giờ, nên mỗi giờ kẻ dò đoán được tối đa 25 trong 1.000.000 tổ hợp.

**Vì sao không dùng thẳng Google ID token cho mọi request?** ID token chỉ sống khoảng 1 giờ và server không thu hồi được. Phiên riêng cho phép đăng xuất từng máy, thu hồi mọi máy, và access token ngắn hạn (15 phút) giới hạn thiệt hại nếu bị lộ.

**Vì sao dùng `me` thay cho `/users/{uid}`?** Người dùng chỉ được xem chính mình, nên client không cần (và không nên) truyền `uid`.

## 2. Đồng bộ (offline-first)

| Method + đường dẫn | Dùng để làm gì |
|---|---|
| `POST /api/v1/sync` | **Một request làm cả hai chiều**: đẩy các thay đổi máy đã làm khi offline, và nhận về những gì thay đổi trên server kể từ lần trước |

Request:

```json
{
  "since": 1520,
  "limit": 200,
  "changes": [
    { "kind": "folder", "id": "<uuid>", "baseVersion": 0, "deleted": false,
      "data": { "name": "Giải tích", "colorHex": "#4F46E5", "createdAt": 1765900000000, "updatedAt": 1765900000000 } },
    { "kind": "note", "id": "<uuid>", "baseVersion": 3, "deleted": false, "purged": false,
      "data": { "title": "Tích phân", "content": "# ...", "folderId": "<uuid>", "pinned": true,
                "reminderAt": null, "createdAt": 1765900000000, "updatedAt": 1765990000000 } }
  ]
}
```

- `since`: cursor lần trước (0 = lấy toàn bộ). `limit`: 1–500, mặc định 200. `changes`: tối đa 100 thay đổi.
- `id` là UUID do app sinh, nên tạo được ghi chú khi offline.
- `baseVersion`: version máy nhận được từ server lần gần nhất (0 nếu mới tạo trên máy).
- `deleted: true` = vào Thùng rác. `purged: true` = xóa vĩnh viễn (chỉ cho ghi chú).

Response:

```json
{
  "results": [ { "kind": "note", "id": "<uuid>", "status": "applied", "version": 4 } ],
  "pulled":  [ { "kind": "note", "id": "<uuid>", "title": "...", "version": 4, "serverSeq": 1533, "deleted": false, "purged": false, "conflictOf": null } ],
  "cursor": 1533,
  "hasMore": false,
  "serverTime": 1765990000500
}
```

App lưu `cursor` để dùng làm `since` lần sau. Nếu `hasMore` là `true` thì gọi tiếp.

**Server xử lý thế nào:**

1. Mọi thứ chạy trong **một transaction** và khóa theo tài khoản (`pg_advisory_xact_lock`). Hai máy của cùng một người sync cùng lúc sẽ được xếp hàng, nên `server_seq` luôn tăng đúng thứ tự.
2. Áp dụng thư mục trước, ghi chú sau, vì ghi chú có thể trỏ vào thư mục vừa tạo.
3. Trả mọi thư mục và ghi chú có `server_seq > since`, **kể cả bản đã xóa và đã xóa vĩnh viễn**, để máy khác biết mà xóa theo.

**Kết quả của từng thay đổi (`status`):**

| status | Khi nào |
|---|---|
| `applied` | Đã ghi, trả `version` mới. Gửi lại y hệt một thay đổi (ví dụ mạng rớt giữa chừng) cũng nhận `applied` mà không tăng version |
| `conflict` | Máy sửa từ bản cũ hơn bản trên server và nội dung khác nhau. Server **giữ bản trên server**, lưu bản của máy thành ghi chú mới "… (bản xung đột)" và trả `copyId`. Không mất chữ nào |
| `kept` | Máy xóa một bản cũ trong khi máy khác đã sửa. Server giữ bản đã sửa, máy nhận lại qua `pulled` |
| `gone` | Ghi chú đã bị xóa vĩnh viễn ở máy khác |
| `rejected` | `ID_TAKEN`: UUID trùng với dữ liệu của tài khoản khác |

**Quy tắc gộp:**

- Sửa thắng xóa: server đã xóa nhưng máy vừa sửa → khôi phục và lưu bản sửa.
- Chỉ đổi ghim, thư mục hoặc nhắc nhở mà nội dung giống bản server → gộp luôn, không tạo bản xung đột.
- Thư mục: bản ghi sau thắng. Trùng tên thì tự đổi thành "Tên (2)", "Tên (3)"…
- Xóa thư mục: ghi chú bên trong chuyển về "Chưa phân loại" trên mọi máy, không bị mất.

**Vì sao app đồng bộ qua `/sync` thay vì gọi các API CRUD ở mục 3–5?**

- Một máy offline cả ngày có thể có hàng chục thay đổi. Gọi từng `PATCH`/`DELETE` là hàng chục lần bắt tay TLS: tốn pin và dễ đứt giữa chừng. Gom thành một lô thì chỉ một request, và lô đó được áp dụng trọn vẹn hoặc không gì cả.
- Kéo theo `server_seq` lấy được **chỉ phần thay đổi**, kể cả việc một ghi chú đã bị xóa, điều mà `GET /notes` không làm được.
- CRUD trả về trạng thái hiện tại, còn máy offline cần biết *đã có gì thay đổi*, kể cả gộp xung đột tự động thay vì dừng lại ở `409`.

**Vì sao không cần `Idempotency-Key`?** Server so nội dung (`content_hash`) và `baseVersion`. Gửi lại cùng một thay đổi thì nhận đúng kết quả cũ, không tạo bản trùng.

**Vì sao không có lỗi "cursor quá cũ" (410)?** Bản ghi đã xóa vĩnh viễn vẫn được giữ lại dưới dạng tombstone (nội dung bị xóa trắng). Một máy offline lâu bao nhiêu khi kết nối lại vẫn nhận đủ, không cần đồng bộ lại từ đầu.

## 3. Thư mục

| Method + đường dẫn | Dùng để làm gì |
|---|---|
| `GET /api/v1/folders` | Cây thư mục: mỗi thư mục có `noteCount` và `children`, kèm `uncategorizedCount` (số ghi chú "Chưa phân loại"), để vẽ thanh bên |
| `POST /api/v1/folders` | Body `{ id?, name, colorHex?, parentId? }`. `id` là UUID do client sinh (tạo được khi offline), bỏ trống thì server sinh. Trả `201` + `Location: /api/v1/folders/{id}` + `ETag: "1"`. Gửi lại y hệt cùng `id` → `200` với bản cũ, không tạo trùng. Trùng tên → `409 FOLDER_NAME_TAKEN` |
| `PATCH /api/v1/folders/{folderId}` | Đổi tên, màu, hoặc chuyển sang thư mục cha khác. **Bắt buộc** `If-Match: "<version>"`. Chuyển vào chính nó hoặc thư mục con của nó → `422 FOLDER_CYCLE` |
| `DELETE /api/v1/folders/{folderId}?notePolicy=uncategorize\|trash` | Xóa thư mục. Ghi chú bên trong **không bị mất**: về "Chưa phân loại" (mặc định) hoặc vào Thùng rác. Thư mục con lên một cấp. Trả `{ id, notePolicy, notes, movedFolders }` |

Không cần `GET /folders/{id}`, vì danh sách thư mục nhỏ và luôn tải cả cây.

## 4. Ghi chú

| Method + đường dẫn | Dùng để làm gì |
|---|---|
| `GET /api/v1/notes?q=&folderId=&pinned=&sort=&cursor=&limit=` | Danh sách ghi chú **đang dùng**. `q`: tìm **tiếng Việt không dấu** trong tiêu đề và nội dung ("tich phan" ra "Tích phân", `%` và `_` là ký tự thường). `folderId`: UUID hoặc `none` (Chưa phân loại). `sort`: `updated` (mặc định), `created`, `title`; ghi chú ghim luôn đứng đầu. `limit` 1–100, mặc định 20. Chỉ trả `excerpt` 300 ký tự. Trả `{ items, nextCursor, hasMore }` |
| `POST /api/v1/notes` | Body `{ id?, title, content, folderId?, pinned?, reminderAt? }`. Server tự tính `content_hash`, gán `version = 1` và `server_seq`. Trả `201` + `Location` + `ETag`. Gửi lại y hệt cùng `id` → `200` với bản cũ |
| `GET /api/v1/notes/{noteId}` | Đầy đủ một ghi chú (kể cả `content`) kèm `ETag`. Gửi `If-None-Match: "<version>"` mà chưa đổi → **`304` không body**. Ghi chú ở Thùng rác → `404 NOTE_IN_TRASH` |
| `PATCH /api/v1/notes/{noteId}` | Sửa tiêu đề, nội dung, ghim, thư mục, nhắc nhở; chỉ gửi trường cần đổi. **Bắt buộc** `If-Match`. Lệch phiên bản → `409 VERSION_CONFLICT` kèm `current` là bản trên server. Không đổi gì thì không tăng version |
| `DELETE /api/v1/notes/{noteId}` | **Chuyển vào Thùng rác** (xóa mềm), bỏ lịch nhắc. Nhận `If-Match` nếu có. Trả trạng thái mới, gồm `deletedAt` và `autoPurgeAt` |

**Phân trang bằng cursor (keyset):** `nextCursor` mã hóa khóa sắp xếp của dòng cuối. Trang sau lấy các dòng "đứng sau" khóa đó, nên thêm hay xóa ghi chú giữa hai lần gọi cũng không bị trùng hay sót như phân trang bằng `offset`. Cursor gắn với kiểu sắp xếp: dùng cursor của `sort=updated` cho `sort=title` → `400 INVALID_CURSOR`.

**Vì sao `PATCH` mà không `PUT`?** `PUT` nghĩa là "thay toàn bộ tài nguyên", nên muốn ghim một ghi chú cũng phải gửi lại cả nội dung Markdown dài. `PATCH` chỉ gửi trường thay đổi, ví dụ `{"pinned": true}`.

**Vì sao `If-Match` bắt buộc khi sửa?** Không có nó, hai người cùng sửa thì người lưu sau âm thầm ghi đè người trước (lost update). Với `If-Match`, người lưu sau nhận `409` kèm bản mới nhất để tự quyết định.

**Vì sao `DELETE` lại là xóa mềm?** Với người dùng, "xóa" nghĩa là ghi chú biến khỏi danh sách. Sau `DELETE`, ghi chú không còn ở `/notes`, chỉ còn ở `/trash/notes`. Hai danh sách là hai tập tài nguyên khác nhau, nên REST vẫn đúng.

## 5. Thùng rác

| Method + đường dẫn | Dùng để làm gì |
|---|---|
| `GET /api/v1/trash/notes?cursor=&limit=` | Ghi chú trong Thùng rác, mới xóa trước, kèm `autoPurgeAt` (ngày tự xóa vĩnh viễn, sau 30 ngày) |
| `POST /api/v1/trash/notes/{noteId}/restore` | **Khôi phục** về danh sách chính. Nếu thư mục cũ đã bị xóa thì về "Chưa phân loại" |
| `DELETE /api/v1/trash/notes/{noteId}` | **Xóa vĩnh viễn**: xóa trắng nội dung, giữ tombstone để máy khác biết mà xóa theo. Chỉ được khi ghi chú đang ở Thùng rác, nếu không → `409 NOTE_NOT_IN_TRASH`. Trả `204` |
| `DELETE /api/v1/trash/notes` | **Dọn sạch** Thùng rác trong một transaction. Trả `{ purged }` |

Server **tự dọn** ghi chú nằm trong Thùng rác quá 30 ngày: lúc khởi động và mỗi 6 giờ (`purgeExpiredTrash`).

Từ app, các thao tác này đi qua `/sync`: vào Thùng rác là `deleted: true`, khôi phục là `deleted: false`, xóa vĩnh viễn là `purged: true`.

**Vì sao Thùng rác là một tài nguyên riêng?** Nó có thao tác riêng (khôi phục, dọn sạch), thông tin riêng (`autoPurgeAt`), và `DELETE` trên nó mang nghĩa khác (xóa vĩnh viễn). Nếu gộp chung vào `/notes?deleted=true` thì `DELETE /notes/{id}` sẽ có hai nghĩa.

**`/restore` có phải động từ trong URL không?** Đúng, đây là ngoại lệ có chủ đích. Khôi phục là một chuyển trạng thái kèm quy tắc (kiểm tra thư mục cũ, tăng `version`), không phải chỉ sửa một trường. Cách viết `POST /{id}/restore` là "custom method" mà Google API Design Guide và GitHub API đều dùng.

## 6. Ảnh trong ghi chú

| Method + đường dẫn | Dùng để làm gì |
|---|---|
| `PUT /api/v1/photos/{name}` | Tải ảnh lên. `name` là `<uuid>.jpg` do app sinh; body là JPEG thô (`Content-Type: image/jpeg`, tối đa 800 KB). Trả `201` nếu mới, `200` nếu đã có |
| `GET /api/v1/photos/{name}` | Tải ảnh về. `404 PHOTO_MISSING` nếu máy kia chưa tải lên. Có `Cache-Control: immutable` vì ảnh không bao giờ đổi |
| `DELETE /api/v1/photos/{name}` | Xóa ảnh khi người dùng gỡ khỏi ghi chú, để thu hồi dung lượng. Trả `204`, không có thì `404` |

Ảnh lưu trong bảng `photos` của PostgreSQL. Ghi chú chỉ chứa đường dẫn Markdown `](photos/<uuid>.jpg)`.

**Vì sao `PUT` với tên do app đặt?** Tên là UUID sinh trên máy, nên ghi chú tham chiếu được ảnh ngay cả khi offline. `PUT` lặp lại không tạo bản trùng, nên thử lại khi mạng rớt là an toàn.

**Vì sao không dùng S3?** Server chạy trên laptop trong mạng LAN, ảnh đã được nén nhỏ, nên PostgreSQL là đủ và gọn hơn.

## 7. AI (Gemini)

| Method + đường dẫn | Body | Trả về |
|---|---|---|
| `POST /api/v1/ai/chat` | `{ message, history?, note?: { title, content } }` | `{ reply }` |
| `POST /api/v1/ai/summarize` | `{ title?, content, style? }`. `style`: `bullet_points` (mặc định), `brief`, `study_guide` (đề cương ôn tập) | `{ summary }` |
| `POST /api/v1/ai/explain` | `{ latex, context? }`: giải thích từng bước một công thức (từ bộ nhận diện chạy trên máy) | `{ explanation }` |
| `POST /api/v1/ai/check` | `{ latex, uncertain?, marked?, image?, context? }`: đọc lại chữ viết rồi đánh giá công thức đúng hay sai (xem dưới) | `{ corrected, recognitionChanges, kind, meaning, issues, correctFormula, note, numericCheck }` |

Đường dẫn cũ `/api/chat`, `/api/summarize`, `/api/explain`, `/api/check` vẫn chạy (cùng một router, chung giới hạn tần suất) để app bản hiện tại không phải sửa.

**Kiểm tra công thức (`/check`)** làm hai bước tách biệt, để công thức người dùng viết sai không bị "sửa đúng" một cách lặng lẽ:

1. **Đọc lại chữ viết:** Gemini so ảnh với LaTeX và sửa chỗ mô hình đọc nhầm. `corrected` là đúng thứ người dùng đã viết, kể cả khi sai về toán; `recognitionChanges` liệt kê các chỗ đã đọc lại.
2. **Đánh giá ý nghĩa:** `kind` là `identity` (hằng đẳng thức), `formula`, `definition` (định nghĩa, đặt ký hiệu), `equation` hoặc `expression`; `meaning` là `correct`, `incorrect` hoặc `unknown` (với `definition`, `correct` nghĩa là cách viết hợp lệ); `issues[]` gồm `{ part, problem, suggestion }`; `correctFormula` chỉ có khi `meaning` là `incorrect` (ngược lại là chuỗi rỗng); `note` là một hai câu cho người dùng: công thức nói về điều gì và vì sao kết luận như vậy (khi `unknown` thì nói còn thiếu thông tin gì).

Dữ liệu gửi lên (chỉ `latex` là bắt buộc; app bản cũ gửi `latex` + `uncertain` vẫn chạy và vẫn nhận `corrected`):

| Trường | Ý nghĩa |
|---|---|
| `uncertain` | Các ký hiệu mô hình không chắc (tối đa 60). Dùng khi không có `marked`. |
| `marked` | LaTeX có đánh dấu chỗ không chắc tại đúng vị trí: `\frac{a}{⟦b\|0.42⟧}` (0.42 là độ tự tin của mô hình). |
| `image` | `{ mimeType: "image/png" \| "image/jpeg", data: base64 }`, tối đa 200 000 ký tự: ảnh mô hình đã nhận. |
| `context` | Tiêu đề ghi chú (tối đa 300 ký tự), để biết môn học và quy ước ký hiệu. |

Máy chủ gọi Gemini với `responseSchema` (trả JSON), rồi **thay số để kiểm tra lại** khi `kind` là `identity` hoặc đẳng thức không có biến (ví dụ `2+3=6`): thay 8 bộ giá trị ngẫu nhiên vào các vế. Kết quả nằm trong `numericCheck: { holds, detail }` (null khi không áp dụng hoặc công thức có ký hiệu chưa hỗ trợ như ∑, ∫, lim, ≤). Hai vế lệch nhau thì `meaning` là `incorrect` dù Gemini nói gì; các vế luôn bằng nhau mà Gemini nói sai thì `meaning` là `unknown` để người dùng tự xem. Phương trình và công thức có biến (`v = s/t`) không thay số được, vì chúng không đúng với mọi giá trị.

- Cần đăng nhập (Bearer JWT), tối đa 12 lần mỗi phút mỗi tài khoản. Khi server chạy chế độ giả lập (không có khóa Gemini) thì không cần đăng nhập.
- `history`: tối đa 20 lượt, tổng 40.000 ký tự.
- Lỗi riêng: `429 GEMINI_QUOTA`, `504 GEMINI_TIMEOUT`, `502 GEMINI_ERROR`.

**Vì sao app gửi kèm nội dung ghi chú thay vì `noteId`?** Bản mới nhất nằm trên điện thoại và có thể chưa được đồng bộ. Nếu server đọc PostgreSQL theo `noteId`, Gemini có thể trả lời dựa trên bản cũ.

**Vì sao dùng `POST` dù chỉ để "hỏi"?**

- Kết quả không cố định (cùng câu hỏi, Gemini có thể trả lời khác), nên không thỏa điều kiện an toàn và lặp lại được của `GET`.
- Nội dung dài không đặt được vào URL; URL còn hay bị ghi vào log.
- Mỗi lần gọi tốn hạn mức.

## 8. Vận hành và định dạng lỗi

| Method + đường dẫn | Dùng để làm gì |
|---|---|
| `GET /health` | Kiểm tra server và PostgreSQL còn sống: `{ ok, name, db, serverTime }`, trả `503` nếu mất kết nối cơ sở dữ liệu. Không cần đăng nhập, không lộ thông tin nội bộ |
| `GET /api/health` | Trạng thái phần AI: tên model, đang chạy giả lập hay thật, Gemini có trả lời được không |
| `GET /api/ping` | App gọi để kiểm tra đã kết nối đúng server NoteCraft trong mạng LAN chưa |

Mọi lỗi có cùng một dạng:

```json
{
  "type": "https://api.notecraft.app/problems/validation-error",
  "title": "Bad Request",
  "status": 400,
  "detail": "…",
  "instance": "/api/v1/sync",
  "code": "VALIDATION_ERROR",
  "error": "…",
  "requestId": "<uuid>"
}
```

App dựa vào `code` để xử lý (ví dụ `INVALID_TOKEN` thì gọi `/auth/refresh`), còn `requestId` dùng để tìm dòng log tương ứng trên server.

## 9. Tổng hợp

| Nhóm | Đường dẫn |
|---|---|
| Đăng nhập | `POST /api/v1/auth/google`, `POST /api/v1/auth/email/start`, `POST /api/v1/auth/email/verify`, `POST /api/v1/auth/admin-login` (Web Admin), `POST /api/v1/auth/refresh`, `POST /api/v1/auth/logout` |
| Hồ sơ | `GET /api/v1/users/me`, `PATCH /api/v1/users/me` |
| Đồng bộ | `POST /api/v1/sync` |
| Thư mục | `GET`, `POST /api/v1/folders`; `PATCH`, `DELETE /api/v1/folders/{folderId}` |
| Ghi chú | `GET`, `POST /api/v1/notes`; `GET`, `PATCH`, `DELETE /api/v1/notes/{noteId}` |
| Thùng rác | `GET`, `DELETE /api/v1/trash/notes`; `POST /api/v1/trash/notes/{noteId}/restore`; `DELETE /api/v1/trash/notes/{noteId}` |
| Ảnh | `PUT`, `GET`, `DELETE /api/v1/photos/{name}` |
| AI | `POST /api/v1/ai/chat`, `/summarize`, `/explain`, `/check` (đường dẫn cũ `/api/*` vẫn chạy) |
| Vận hành | `GET /health`, `GET /api/health`, `GET /api/ping` |

**Kiểm thử:** `server/test/integration/rest.db.test.js` chạy với PostgreSQL thật (`npm run test:db`), gồm: ETag/`If-Match`/304, xung đột 409, tìm không dấu, phân trang đủ cả 3 kiểu sắp xếp, chống vòng lặp thư mục, Thùng rác và tự dọn 30 ngày, REST ↔ `/sync` thấy thay đổi của nhau, không đọc được dữ liệu người khác.

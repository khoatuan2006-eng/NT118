# Dữ liệu NoteCraft

Android lưu trên Room, đăng nhập qua Firebase Authentication và gửi Firebase ID token qua HTTPS. Mọi truy cập Firestore của bản mới đi qua Express. Server chỉ dùng UID trong token đã xác minh. Gemini và đồng bộ dữ liệu dùng chung máy chủ, có giới hạn số yêu cầu riêng.

## Cấu hình và chuyển từ phiên bản cũ

1. Chuẩn bị HTTPS theo [hướng dẫn chạy trên laptop](../README.md). Giữ nguyên project và database mặc định. Server đọc project ID từ `app/google-services.json` hoặc `FIREBASE_PROJECT_ID` trong `server/.env`.
2. Cấp [Application Default Credentials](https://firebase.google.com/docs/admin/setup) cho tiến trình Node.js. Dùng danh tính máy chủ có quyền đọc và ghi Firestore trong đúng project, chẳng hạn vai trò IAM `roles/datastore.user`. Với file JSON của tài khoản dịch vụ, lưu ngoài repo và đặt `GOOGLE_APPLICATION_CREDENTIALS=C:/Users/YourName/.config/notecraft/service-account.json` trong `server/.env`. File cấu hình Android chỉ cung cấp mã dự án. Giữ khóa riêng ngoài APK, Git và tin nhắn.
3. Trong `server/`, chạy `npm ci`, `npm run check:db` rồi khởi động lại bằng `npm start`. Lệnh kiểm tra chỉ đọc một đường dẫn ngẫu nhiên. `GET /api/ping` chỉ xác nhận máy chủ đang nhận kết nối. `GET /api/health` kiểm tra Gemini.
4. Đồng bộ hết ghi chú đang chờ trên các máy cũ. Cài đè APK mới để giữ Room và ảnh. Dùng **Tài khoản → Đồng bộ ngay** trên máy có ảnh gốc. Thử tạo và đọc lại một ghi chú từ máy thứ hai, đổi tên hiển thị và kiểm tra ảnh. Không cần di chuyển các ghi chú trên Firestore.
5. Trước khi mở cho người dùng, so sánh Rules đang chạy với [firestore.rules](../firestore.rules) rồi Publish trong Firebase Console. File chặn mọi yêu cầu từ SDK client trên toàn database. Nếu project còn ứng dụng khác, rà soát phạm vi trước khi áp dụng. Bản cũ không thể đồng bộ sau khi khóa. Firebase Admin dùng IAM và không bị các Rules này chặn.

Khi laptop tắt hoặc không cùng mạng, ghi chú tiếp tục nằm trong Room. Đồng bộ chờ kết nối lại. Nếu gặp lỗi sau khi chuyển, giữ nguyên Room và sửa kết nối hoặc quyền Admin trước khi thử lại. Không gỡ ứng dụng để xử lý lỗi đồng bộ.

## Hợp đồng REST

Gửi `Authorization: Bearer <Firebase ID token>` cho các route dữ liệu, kể cả khi Gemini đang ở chế độ mẫu. JSON ghi chú gồm `id, title, content, category, pinned, createdAt, updatedAt, isDeleted`. Thời gian tạo và sửa là số mili giây Unix. UID, thời gian đồng bộ, lời nhắc cục bộ và quyền truy cập không nằm trong payload.

| API                                                  | Cách dùng                                                                                                                                                                                                                                      |
| ---------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| GET và PUT /api/users/me                             | Lấy hồ sơ, cập nhật bằng `{"name":"Khoa"}`. Chỉ tên tùy chỉnh được lưu vào `users/{uid}`.                                                                                                                                                      |
| POST /api/notes                                      | Tạo ghi chú có ID duy nhất.                                                                                                                                                                                                                    |
| GET /api/notes/:id                                   | Trả về `note` và `baseHash` của bản hiện tại.                                                                                                                                                                                                  |
| PUT /api/notes/:id                                   | Gửi trường ghi chú trừ ID. Dùng header `If-Match` bằng baseHash mới nhất.                                                                                                                                                                      |
| DELETE /api/notes/:id và POST /api/notes/:id/restore | Xóa mềm và khôi phục. Cùng yêu cầu If-Match. Phiên bản cũ trả 409.                                                                                                                                                                             |
| POST /api/sync                                       | Android gửi từng `{note,baseHash}`. Chuỗi rỗng cho bản mới. Server trả `WRITE`, `ADOPT` hoặc `KEEP_BOTH` và bản đã xác nhận. Trường hợp cuối, Android tạo bản sao cục bộ và gửi bằng ID mới.                                                   |
| GET /api/notes                                       | Trả `items` gồm cả thùng rác, `readSeconds` và `next`. Mặc định 20, tối đa 25 bản mỗi trang. Giữ nguyên `since` khi truy vấn thay đổi và truyền các trường trong `next` làm query tiếp theo. Sau trang cuối mới lưu readSeconds của trang đầu. |
| POST /api/images                                     | Body nhị phân `image/jpeg`, header `X-Image-Name` dạng UUID.jpg chữ thường, tối đa 800 KiB. Tên đã tồn tại trả 409.                                                                                                                            |
| GET /api/images/:name                                | Đọc ảnh cùng tài khoản. 404 nếu chưa có.                                                                                                                                                                                                       |

Ghi chú nằm ở `users/{uid}/notes/{id}`. Ảnh ở `users/{uid}/photos/{name}` tính vào dung lượng và lưu lượng Firestore. Ảnh lớn được nén trên điện thoại, bản gốc trên máy giữ nguyên. Xóa liên kết ảnh chưa thu hồi dung lượng cloud. Thùng rác giữ ảnh để khôi phục. Dự án chưa dùng Cloud Storage.

## Kiểm thử

- `npm test` chạy test không cần tài khoản thật. Bài tích hợp Firestore chỉ chạy khi có emulator.
- Chạy Firestore Emulator cho `demo-notecraft` với file Rules trên. Trong PowerShell ở thư mục server, đặt `$env:FIRESTORE_EMULATOR_HOST="127.0.0.1:8877"` theo cổng emulator và chạy `npm test`. Sau đó dùng `Remove-Item Env:FIRESTORE_EMULATOR_HOST` trước khi chạy server thật. Kiểm thử tích hợp dùng UID mô phỏng trong tiến trình test.
- [Postman](NoteCraft.postman_collection.json) dùng biến môi trường riêng `firebaseIdToken`. Chỉ dùng dữ liệu thử cho các yêu cầu ghi.

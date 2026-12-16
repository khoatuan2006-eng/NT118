# NoteCraft: hướng dẫn chạy và chia việc

## 1. Chạy lần đầu (chưa cần Firebase)
1. Android Studio → **Open** → chọn thư mục `NoteCraft`.
2. Bấm **Sync Project with Gradle Files**, đợi tải thư viện.
3. Bấm **Run**. Ở màn hình đăng nhập chọn **Dùng không cần tài khoản**.

Chưa có `app/google-services.json` thì app vẫn chạy: ghi chú lưu trong Room, chỉ chưa đăng nhập và đồng bộ được.

## 2. Bật đăng nhập Google và đồng bộ
1. Vào https://console.firebase.google.com → **Add project**.
2. **Add app → Android**, package name `com.example.notecraft`.
3. Lấy SHA-1: trong Android Studio mở tab **Gradle** → `NoteCraft > Tasks > android > signingReport` (hoặc chạy `gradlew signingReport`), chép dòng `SHA1` của `debug` vào Firebase.
4. Tải `google-services.json`, đặt vào thư mục `app/`.
5. **Authentication → Sign-in method → Google → Enable**.
6. Tạo Firestore nếu dự án chưa có database. Cấu hình [máy chủ dữ liệu](server/README.md) trước khi chuyển ứng dụng đang dùng.
7. Sync Gradle rồi cài bản mới. Sau khi xác nhận API hoạt động, áp dụng `firestore.rules` để khóa truy cập trực tiếp. Bản cũ sẽ ngừng đồng bộ sau khi khóa.

Mỗi máy build debug có SHA-1 riêng: cả hai thành viên đều phải thêm SHA-1 của mình vào cùng project Firebase.

### Đồng bộ và kiểm tra dữ liệu

- Cài cập nhật trực tiếp để Room chuyển từ phiên bản 1 sang 2. Gỡ app sẽ làm mất các bản chỉ có trên máy.
- Đăng nhập sẽ gắn các ghi chú khách với tài khoản vừa đăng nhập. Khi đăng xuất, dữ liệu của tài khoản đó vẫn nằm trong Room, chờ chính tài khoản đó đăng nhập lại.
- Khi liên lạc được với Node.js, WorkManager gửi các sửa đổi đang chờ qua HTTPS. Server xác minh Firebase ID token và ghi trong transaction. Sau khi sửa, app tải thay đổi theo mốc giờ Firestore cấp. Đồng bộ thủ công và định kỳ đọc theo trang để nhận cả dữ liệu phiên bản cũ.
- Ảnh JPEG được đồng bộ riêng qua API, tối đa 800 KiB mỗi bản trên cloud. Mở Tài khoản để xem số ghi chú chờ gửi và số ảnh đã đồng bộ. Lần đầu cần đồng bộ từ máy có ảnh gốc.
- Khi hai máy sửa cùng một ghi chú, bản đã lưu trên cloud giữ mã gốc. Phần sửa còn lại được lưu thành “Bản sao xung đột”. Nếu một máy xóa trong lúc máy kia sửa, phần sửa vẫn được giữ. Xóa là xóa mềm, trường `isDeleted` vẫn tồn tại để máy offline nhận được thao tác xóa.
- Lần đầu nâng cấp, ghi chú đang sửa dở chưa có mốc đối chiếu có thể sinh bản sao để bảo toàn nội dung.

#### Kiểm tra bằng hai thiết bị

1. Đăng nhập cùng tài khoản trên A và B. Tạo ghi chú thử trên A, bấm Đồng bộ ngay trên cả hai máy. Kiểm tra nội dung trên B.
2. Ngắt mạng A rồi sửa ghi chú. Sửa cùng ghi chú trên B và đồng bộ. Nối lại mạng A, đồng bộ A rồi B. Kiểm tra cả hai nội dung còn tồn tại và đồng bộ lại không tạo thêm bản sao.
3. Xóa bản thử trên A, đồng bộ B. Kiểm tra ghi chú đã biến mất trên B.
4. Đăng xuất A, đăng nhập tài khoản khác. Kiểm tra danh sách, tìm kiếm và thông báo không hiện ghi chú tài khoản cũ.

Chạy `./gradlew testDebugUnitTest connectedDebugAndroidTest` để kiểm tra REST, logic đồng bộ và Room. Bài kiểm tra qua server thật mặc định được bỏ qua. Khi thiết bị đã đăng nhập và đã cài cả hai APK debug, chạy `adb shell am instrument -w -e live true -e class com.example.notecraft.SyncIntegrationTest com.example.notecraft.test/androidx.test.runner.AndroidJUnitRunner`. Bài này đọc hồ sơ và tối đa 5 ghi chú qua API.

## 3. Chạy máy chủ Node.js (dữ liệu và AI)

**Android → HTTPS → Node.js trên laptop → Firestore hoặc Gemini**. Android dùng Firebase Authentication để đăng nhập và lấy ID token. Chỉ server giữ thông tin xác thực quản trị và khóa Gemini.

### Cài một lần trên laptop
1. Cài Node.js bản LTS (https://nodejs.org), cần Node 22 trở lên.
2. Mở khóa tường lửa: bấm đúp `server/mo-firewall.bat` → bấm Yes ở hộp thoại quyền Administrator. (Mở TCP 3000 cho API và UDP 41234 cho tự tìm.)
3. Lấy khóa miễn phí tại https://aistudio.google.com/apikey. Chép `server/.env.example` thành `server/.env` và điền `GEMINI_API_KEY=...`. Không điền thì server chạy **chế độ thử** (trả lời mẫu), vẫn dùng để test app. Biến môi trường `GEMINI_API_KEY` / `GEMINI_MODEL` của Windows cũng được đọc nếu không có `.env`.

4. Trong thư mục `server`, chạy `npm ci`, sau đó `npm run cert` với OpenSSL (có trong Git for Windows). Máy hiện tại đã có chứng chỉ. Lệnh tạo khóa riêng trong `server/.tls/` và chép chứng chỉ công khai vào `app/src/main/res/raw/notecraft_lan.pem`. Chỉ chia sẻ chứng chỉ công khai cho người build app. Không đưa khóa riêng lên Git.
5. Build và cài lại app sau khi đổi chứng chỉ. Chứng chỉ có hạn 365 ngày. Khi cần cấp mới, chuyển thư mục `.tls` cũ ra ngoài dự án, chạy lại `npm run cert`, khởi động lại server và build lại app. Khi hai thành viên cùng dùng một server, cả hai build với cùng chứng chỉ công khai.
6. Firebase Admin đọc mã dự án từ `app/google-services.json`. Nếu chạy riêng, đặt `FIREBASE_PROJECT_ID` trong `server/.env`. Để truy cập Firestore, cấu hình [Application Default Credentials](server/README.md) và chạy `npm run check:db`.

### Mỗi lần dùng
1. Bật **Mobile Hotspot** trên laptop (Settings → Network → Mobile hotspot), điện thoại bắt Wi-Fi đó. Laptop sẽ có địa chỉ `192.168.137.1`.
   Cách ngược lại (điện thoại phát hotspot, laptop kết nối vào) cũng được, địa chỉ khi đó do server in ra.
2. Đóng cửa sổ máy chủ cũ trước khi chạy lại. Bấm đúp `server/chay-server.bat`. Cửa sổ in danh sách địa chỉ và dòng `[OK] Đã truy cập model Gemini`.
3. Đăng nhập Google để dùng Gemini thật. Bấm biểu tượng bong bóng Σ ở danh sách hoặc trong ghi chú rồi gửi câu hỏi.
4. App tự kiểm tra máy chủ qua HTTPS. Lần đầu dùng địa chỉ hotspot `192.168.137.1:3000`. Nếu máy chủ đã đổi địa chỉ, app thử lại địa chỉ đã lưu, hotspot và dò UDP trong mạng rồi lưu máy chủ hợp lệ.

Không kết nối được thì kiểm tra theo thứ tự: server đang chạy → hai máy chung mạng → đã chạy `mo-firewall.ps1` → mạng Wi-Fi của laptop đặt là *Private* → chạy `npm run check` trong thư mục `server` để kiểm tra HTTPS, Firebase Admin và khả năng đọc thông tin model. Lệnh này chạy trên cổng tạm ở localhost. Trình duyệt thông thường chưa tin cậy chứng chỉ LAN. Android kiểm tra tên `notecraft.invalid` với chứng chỉ đóng gói sẵn và kết nối tới IP đã lưu.

### API (test bằng Postman: import `server/NoteCraft.postman_collection.json`)
Postman dùng `https://localhost:3000`. Thêm chứng chỉ công khai `server/.tls/server.pem` vào CA Certificates trong Postman. Khi có khóa Gemini, đặt biến môi trường riêng `firebaseIdToken` bằng ID token hiện hành của người dùng Firebase. Không lưu token vào collection. Android tự lấy token và thử làm mới một lần sau lỗi 401. Chế độ khách dùng được ghi chú offline và API trả lời mẫu nếu server không cấu hình khóa Gemini.

| Phương thức | Đường dẫn | Body | Trả về |
|---|---|---|---|
| GET | `/api/health` | | `{ok, name, gemini, model, mock, authRequired}` |
| POST | `/api/chat` | `{message, note?:{title,content}, history?:[{role,text}]}` | `{reply}` |
| POST | `/api/summarize` | `{title, content}` | `{summary}` |
| POST | `/api/explain` | `{latex, context?}` | `{explanation}` |

Ba API POST nhận JSON tối đa 256 KiB và yêu cầu `Authorization: Bearer <Firebase ID token>` khi dùng Gemini thật. Tối đa 60 yêu cầu/phút/IP và 12 yêu cầu/phút/UID cho cả ba API. Bộ đếm nằm trong RAM của một tiến trình, được đặt lại khi khởi động lại. Mỗi câu hỏi hoặc công thức tối đa 4.000 ký tự, nội dung ghi chú 20.000, tiêu đề 300, ngữ cảnh công thức 200. Lịch sử tối đa 20 lượt, mỗi lượt 16.000 và tổng 40.000 ký tự. Giới hạn đầu ra Gemini là 3.072 token.

`GET /api/health` công khai. `ok` phản ánh server đang chạy, `gemini` phản ánh kết quả truy cập thông tin model được lưu tối đa 30 giây. API tạo nội dung vẫn có thể hết hạn mức.

Lỗi trả về `{error, code, requestId}`. Mã 400 báo dữ liệu sai, 401 yêu cầu đăng nhập, 413 nội dung quá lớn, 415 sai định dạng, 429 vượt tần suất hoặc hạn mức Gemini, 502/504 lỗi dịch vụ AI, 503 dịch vụ xác thực tạm gián đoạn. Có thể dùng `requestId` để đối chiếu log. Chạy `npm test` trong thư mục `server` để kiểm thử với Gemini giả lập.

### Hạn mức Gemini

`NOTECRAFT_PRIMARY_MODEL` ưu tiên hơn biến `GEMINI_MODEL` của Windows. Cấu hình trong `server/.env` dùng `gemini-3.5-flash-lite` trước và `GEMINI_FALLBACK_MODEL=gemini-3.1-flash-lite` sau. `GEMINI_RPM` là JSON ánh xạ tên model sang số lượt trong 60 giây. Mức 5 mỗi model là giới hạn tạm của ứng dụng, cần đối chiếu với [AI Studio](https://aistudio.google.com/rate-limit). Bộ đếm nằm trong RAM một tiến trình. Không cộng RPM của nhiều key cùng dự án.

Mỗi yêu cầu thử tối đa hai model. Nếu có lỗi tạm thời, hết thời gian hoặc hết RPM riêng của một model, app có thể dùng model còn lại. Lỗi 429 không xác định phạm vi sẽ tạm dừng cả nhóm theo thời gian Google yêu cầu hoặc 60 giây trước khi thử lại. Nếu hết quota ngày, chờ đến lúc quota được cấp lại. `GEMINI_BACKUP_KEY` là khóa thay thế tùy chọn trong cùng dự án, chỉ dùng khi Google báo khóa không hợp lệ, hết hạn hoặc trả 401. Khi đổi khóa hãy cập nhật cả biến môi trường trùng tên trên Windows nếu có. Khởi động lại server để áp dụng.

## 4. Cấu trúc code

| Thư mục | Nội dung | Người phụ trách |
|---|---|---|
| `data/local` | Room: `NoteEntity`, `NoteDao`, `AppDatabase` | Người 1 |
| `data/NoteRepository.kt` | Nơi duy nhất ViewModel đọc/ghi ghi chú | Người 1 |
| `data/auth` | Đăng nhập Google (Credential Manager + Firebase Auth) | Người 1 |
| `data/sync` | Đồng bộ Room ↔ API Node.js, `SyncWorker` chạy nền | Người 1 |
| `reminder` | Nhắc ôn tập bằng WorkManager + thông báo | Người 1 |
| `ui/notes`, `ui/editor`, `ui/login`, `ui/account` | Màn hình Compose + ViewModel | Người 1 |
| `ui/components/MarkdownText.kt` | Hiển thị Markdown + LaTeX (Markwon) | Người 1 |
| `data/remote` | Retrofit/OkHttp gọi server, tự tìm server (UDP), lưu địa chỉ | Người 1 |
| `ui/chat` | Màn hình chatbot Gemini | Người 1 |
| `server/` | Node.js + Express quản lý hồ sơ, ghi chú, ảnh và Gemini | Người 1 |
| `ai/` | Nhận diện công thức (CameraX, bảng viết tay, LiteRT) | **Người 2** |

## 5. Điểm nối với phần AI (Người 2)
- Màn hình `ai/FormulaScreen.kt` hiện chỉ cho nhập LaTeX bằng bàn phím.
- Người 2 thay nội dung màn hình này bằng bảng viết tay + LiteRT, **giữ nguyên** chữ ký `FormulaScreen(onCancel, onResult)`.
- `onResult(latex)` nhận chuỗi LaTeX **thô**, ví dụ `\frac{a}{b}`, không kèm `$$`. Màn hình soạn thảo tự bọc thành `$$\frac{a}{b}$$` và chèn tại con trỏ.
- Thêm thư viện thì nhắn Người 1 sửa `gradle/libs.versions.toml` và `app/build.gradle.kts`.

## 6. Cú pháp trong ghi chú
- Markdown: `# tiêu đề`, `**đậm**`, `*nghiêng*`, `- danh sách`, `- [ ] việc cần làm`, `> trích dẫn`, `` `code` ``, bảng.
- Công thức trong dòng: `Diện tích $$S = \pi r^2$$`.
- Công thức riêng một khối: dòng `$$`, dòng công thức, dòng `$$`.

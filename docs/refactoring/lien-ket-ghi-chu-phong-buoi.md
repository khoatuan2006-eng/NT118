# NoteCraft · Liên kết ghi chú cá nhân với buổi học

**Trạng thái** — Đề xuất thiết kế và kế hoạch triển khai. Hiện trạng được đối chiếu với mã nguồn tại `80991cb`.

**Mục tiêu** — Sinh viên bắt đầu từ sổ cá nhân hoặc phòng học đều mở được đúng ghi chú. Khi bản chung được công bố, sinh viên có thể đối chiếu, xem nguồn và bổ sung có chọn lọc mà vẫn giữ bản gốc.

## 1. Hai liên kết cốt lõi

| Liên kết | Người dùng nhận được gì? | Giới hạn |
|---|---|---|
| Thư mục ↔ Phòng | Mở nhanh phòng từ thư mục và chọn sẵn nơi lưu bài mới | Mỗi thành viên tự chọn thư mục. Thành viên khác không thấy nội dung thư mục. |
| Ghi chú ↔ Buổi | Từ buổi mở đúng bài đang viết. Từ bài viết quay lại buổi hoặc xem bản chung. | Mỗi người có tối đa một ghi chú đang liên kết trong mỗi buổi. |

Hai liên kết độc lập. Có thể gắn một ghi chú vào buổi mà không liên kết thư mục. Chuyển ghi chú sang thư mục khác không tự đổi buổi hay quyền chia sẻ.

```mermaid
flowchart LR
  subgraph Personal["Cá nhân"]
    F[Thư mục] --> N[Ghi chú]
  end
  subgraph Group["Cộng tác"]
    R[Phòng] --> S[Buổi]
    S --> D[Bản nháp tổng hợp]
    D -->|Chủ phòng duyệt| M[Bản chung]
  end
  F <-.->|Tùy chọn| R
  N <-->|Mở qua lại| S
  M --> C[Đối chiếu riêng]
  N --> C
  C -->|Chỉ thêm ý đã chọn| N
```

## 2. Hiện trạng và phần cần thay đổi

| Luồng | Đã có trong mã nguồn | Cần bổ sung |
|---|---|---|
| Thư mục và phòng | Quản lý riêng hai đối tượng | Ánh xạ theo tài khoản, điều hướng hai chiều, chọn thư mục mặc định |
| Từ ghi chú đến buổi | Gắn ghi chú riêng tư, hiển thị trạng thái liên kết | Mở thẳng buổi đã gắn, ưu tiên phòng tương ứng với thư mục |
| Từ buổi đến ghi chú | Tạo, chọn hoặc mở sổ cá nhân | Tự điền tiêu đề và thư mục, tránh tạo trùng khi thử lại |
| Bản chung và đối chiếu | Có duyệt, công bố, chọn sẵn ghi chú liên kết, đối chiếu thủ công hoặc AI và nối thêm ý | Đặt hai chế độ xem trong cùng tab, hiển thị kết quả theo phiên bản và cho phép quay về sổ |

Mã liên quan gồm [điều hướng Android](../../app/src/main/java/com/example/notecraft/ui/AppNav.kt), [liên kết từ trình soạn thảo](../../app/src/main/java/com/example/notecraft/ui/spaces/SendToSessionSheet.kt), [màn hình buổi](../../app/src/main/java/com/example/notecraft/ui/spaces/SessionFeedScreen.kt), [đối chiếu](../../app/src/main/java/com/example/notecraft/ui/spaces/SessionCompare.kt) và [ràng buộc dữ liệu](../../server/migrations/012_session_notebooks.sql).

## 3. Hành trình sử dụng

### 3.1. Tham gia phòng

Sau khi tham gia **NT118**, ứng dụng đề nghị **Tạo thư mục NT118**, **Chọn thư mục có sẵn** hoặc **Để sau**. Có thể thay đổi trong cài đặt phòng.

- Trong thư mục, chạm vào tên phòng để mở phòng.
- Trong phòng, chọn **Sổ cá nhân** để mở thư mục đã liên kết.
- Nếu tên thư mục trùng, cho người dùng chọn. Không tự ghép theo tên.
- Khi đổi liên kết, ghi chú cũ giữ nguyên vị trí. Thiết lập mới áp dụng cho các bài tạo sau đó.

### 3.2. Bắt đầu từ buổi

```mermaid
flowchart TD
  A[Mở buổi] --> B{Đã liên kết ghi chú?}
  B -->|Có| C[Tiếp tục ghi bài]
  B -->|Chưa| D{Buổi đang mở?}
  D -->|Có| E{Chọn cách bắt đầu}
  E -->|Tạo mới| F[Điền tên buổi và thư mục nếu có]
  E -->|Chọn từ sổ| G[Giữ tiêu đề và vị trí cũ]
  F --> H[Liên kết riêng tư]
  G --> H
  H --> C
  D -->|Không| I[Xem bản chung nếu đã công bố]
```

Ví dụ, mở **NT118 → Buổi 5 · Room Database → Bắt đầu ghi bài** sẽ tạo bài trong thư mục NT118 đã chọn. Lần sau nút chuyển thành **Tiếp tục ghi bài**. Nếu chưa chọn thư mục, dùng vị trí mặc định trong sổ.

### 3.3. Bắt đầu từ ghi chú

| Trạng thái | Hành động ưu tiên trong trình soạn thảo |
|---|---|
| Chưa liên kết | **Liên kết buổi** mở danh sách buổi đang mở. Ưu tiên phòng của thư mục hiện tại. |
| Đã liên kết | Chạm tên buổi để mở. Nếu có nhiều liên kết, hiển thị danh sách để chọn. |
| Buổi đã đóng, chưa công bố | Hiện **Đang chờ bản chung**. Vẫn có thể sửa sổ riêng. |
| Đã công bố | **Đối chiếu ngay** mở đúng buổi, bản chung và ghi chú đang xem. |
| Mất quyền vào phòng | Giữ ghi chú cá nhân và giải thích vì sao không mở được buổi. |

Sau khi liên kết thành công, thông báo có nút **Mở buổi**. Nút quay lại đưa người dùng về đúng màn hình trước đó, giữ bản nháp và vị trí con trỏ.

## 4. Bản chung và đối chiếu trong Buổi

Giữ ba tab **Ghi chú · Thành viên · Bản chung**. Khi vào buổi lần đầu, ưu tiên Ghi chú nếu đang học và Bản chung nếu đã công bố. Không tự đổi tab khi người dùng đang thao tác.

Trong tab **Bản chung**, dùng hai chế độ **Tất cả** và **Đối chiếu với tôi**. Chế độ thứ hai chọn sẵn ghi chú đã gắn. Nếu chưa có, cho phép chọn một bài để so sánh riêng mà không tự liên kết hoặc chia sẻ bài đó.

| Kết quả | Ví dụ | Hành động |
|---|---|---|
| Đã có | Hai cách diễn đạt cùng mô tả Room dùng SQLite | Không chọn để chèn lại |
| Còn thiếu | Bản chung có phần Migration, sổ cá nhân chưa có | Chọn ý để nối vào cuối sổ |
| Khác thông tin | Sổ ghi 25/12, bản chung đã duyệt 27/12 | Hiện cả hai giá trị và nguồn. Cho mở ghi chú để tự sửa. |

- Chỉ đối chiếu các ý đã công bố. Ý chưa được duyệt không tính vào tỷ lệ.
- Hiển thị số ý đã có, còn thiếu và khác thông tin. Ví dụ **10/15 ý đã có** mô tả độ bao phủ của bài ghi, không phải điểm hiểu bài.
- Khi chưa có ý hợp lệ, hiển thị trạng thái trống. Không tính phần trăm trên mẫu số 0.
- Cho chọn **Tự đối chiếu trên máy** hoặc **Đối chiếu bằng AI**. Trước khi gọi AI, nêu rõ nội dung sẽ gửi qua máy chủ tới Gemini. Mở tab không tự gửi dữ liệu.
- Sau khi xác nhận, nối các ý đã chọn dưới tiêu đề **Bổ sung · Tên buổi**. Hiện **Mở ghi chú** và đánh dấu kết quả cũ cần cập nhật. Không tự gọi AI lần nữa.

## 5. Quyền riêng tư và tình huống lỗi

| Tình huống | Xử lý mong muốn |
|---|---|
| Gắn bài vào buổi | Mặc định riêng tư. Chỉ đưa bài vào tổng hợp khi tác giả cho phép. |
| Chỉ dùng để tổng hợp | Cho phép AI xử lý văn bản. Thành viên khác không mở được bài gốc qua buổi. |
| Chia sẻ với phòng | Thành viên được xem bài theo quyền của buổi. Không mở quyền với cả thư mục. |
| Rời phòng hoặc gỡ liên kết | Giữ sổ cá nhân. Dừng truy cập dữ liệu phòng khi không còn tư cách thành viên. |
| Xóa thư mục liên kết | Bỏ ánh xạ đã mất hiệu lực. Không xóa phòng hoặc buổi. |
| Mất mạng khi tạo bài | Lưu bài vào Room, báo liên kết chưa hoàn tất. Khi thử lại dùng đúng ID đã tạo. |
| Hai thiết bị gắn bài khác nhau | Tải lại liên kết hiện hành, cho người dùng quyết định. Không thay thế ngầm. |
| Buổi đã đóng | Giữ bản nguồn tại thời điểm đóng. Sửa sổ cá nhân không tự sửa bản đã công bố. |
| Sổ hoặc bản chung thay đổi khi đối chiếu | Dừng thao tác chèn từ kết quả cũ, yêu cầu tải lại và kiểm tra. |
| Gemini không khả dụng | Vẫn đọc được bản chung đã tải và có thể đối chiếu thủ công. |

## 6. Thiết kế dữ liệu đề xuất

- **Thư mục – Phòng**. Đề xuất bảng PostgreSQL `space_folder_links` gồm `user_uid`, `space_id`, `folder_id`, `updated_at`. Khóa duy nhất theo người và phòng. Một thư mục có thể xuất hiện trong nhiều liên kết, khi đó giao diện cho chọn phòng. Máy chủ lấy tài khoản từ phiên đăng nhập và kiểm tra cả quyền sở hữu thư mục lẫn tư cách thành viên.
- **Ghi chú – Buổi**. Tận dụng `space_posts.source_note_id`, `visibility` và chỉ mục `one_notebook_per_session` hiện có. Không tạo bảng thứ hai lưu cùng quan hệ. Tránh thay đổi hành vi của các bài đăng cũ.
- **Đối chiếu**. Ưu tiên lưu kết quả cục bộ trong Room, tách theo tài khoản, buổi, ghi chú, phiên bản nội dung cá nhân và phiên bản bản chung. Không dùng kết quả cũ sau khi sửa bài, đổi tài khoản hoặc mất quyền.
- **Đồng bộ kết quả**. Chỉ cân nhắc `session_comparisons` nếu cần xem lại trên thiết bị khác. Chưa cần triển khai trong đợt đầu.

## 7. Lộ trình và tiêu chí nghiệm thu

| Giai đoạn | Phạm vi | Kiểm tra đạt |
|---|---|---|
| 1 | Thư mục ↔ Phòng | Hai tài khoản cùng phòng chọn hai thư mục khác nhau. Đổi liên kết không ảnh hưởng người kia. |
| 2 | Ghi chú ↔ Buổi | Mở đúng buổi từ bài và quay lại đúng bài, không mất bản nháp. |
| 3 | Tạo và mở lại bài | Bấm nhanh hai lần hoặc thử lại sau mất mạng không tạo bài trùng. |
| 4 | Trạng thái buổi | Hiển thị đúng hành động khi đang mở, chờ duyệt và đã công bố. |
| 5 | Bản chung ↔ Đối chiếu | Kiểm tra đủ ba loại kết quả. Chọn một ý thì chỉ một ý được thêm. |
| 6 | Phiên bản và bộ nhớ cục bộ | Mở lại kết quả còn hiệu lực không gọi AI thêm. Thay đổi một trong hai nguồn làm kết quả hết hiệu lực. |
| 7 | Kiểm thử hồi quy | Kiểm tra hai tài khoản, hai thiết bị, mất mạng, đổi quyền, rời phòng và dữ liệu cũ. |

### Kịch bản nghiệm thu xuyên suốt

1. A tạo phòng NT118, B tham gia. Mỗi người liên kết một thư mục riêng.
2. A tạo Buổi 5 và ghi hạn nộp 25/12. B liên kết bài có sẵn ghi 27/12 và thêm ý Migration.
3. Kiểm tra hai bài mặc định riêng tư. Sau đó cả hai chủ động cho phép tổng hợp.
4. Chủ phòng đóng buổi, xem hai nguồn mâu thuẫn, chọn 27/12 và công bố.
5. A mở đối chiếu từ ghi chú, thấy hạn nộp khác và thiếu Migration. A chỉ chọn Migration.
6. Xác nhận bài A vẫn ghi 25/12 và có thêm Migration đúng một lần. Bài B và bản chung không đổi.
7. A rời phòng, mở lại bài cá nhân khi mất mạng. Xác nhận bài vẫn còn và tài khoản B không thấy kết quả đối chiếu của A.

**Ngoài phạm vi đợt này** — Hợp nhất toàn bộ giao diện Chat và Agent, tự tạo lịch ôn, thay hệ quản trị cơ sở dữ liệu hoặc viết lại trình soạn thảo.

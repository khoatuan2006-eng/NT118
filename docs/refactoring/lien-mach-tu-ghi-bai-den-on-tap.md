# NoteCraft · Từ ghi bài đến ôn tập

## Trải nghiệm cần kiểm chứng

Trong giờ học, sinh viên có thể dừng viết để xem một thông tin từ bạn cùng lớp rồi tiếp tục đúng chỗ. Sau giờ học, họ biết điều gì thay đổi, tự quyết định có sửa sổ riêng và có thể ôn lại đúng phần đó. Đây là giả thuyết về lý do quay lại ứng dụng. Chưa có dữ liệu giữ chân người dùng.

## Quan sát trên Galaxy A13

| Hành trình | Điểm đứt | Hướng xử lý |
|---|---|---|
| Ghi bài → Bản chung → Ghi bài | Dựng lại editor, lặp hàng thư mục và buổi | Đã giữ editor trong buổi và thu gọn hàng liên kết |
| Chọn ý → xem lại bài → Đối chiếu | Dấu tích mất dù bài không đổi | Giữ lựa chọn theo tài khoản, buổi, bài và phiên bản hai nguồn |
| Thấy hạn nộp khác → Mở ghi chú để tự sửa | Mở đúng bài nhưng phải tự tìm dòng | Ưu tiên tiếp theo là định vị đoạn, cho xem hai nguồn cùng lúc |
| Xem bài bạn → dùng một ý | Thẻ có Bình luận và Lưu về sổ, lưu cả bài dễ sinh bản trùng | Thử thao tác chọn đoạn rồi chèn kèm nguồn, cho hoàn tác |
| Kết thúc buổi → ôn lại | Chưa kiểm chứng đường đi từ nhắc ôn đến phần cần xem | Thử hẹn ôn ngay sau khi xử lý ý, thông báo mở đúng bài |

## Thiết kế lượt sửa thông tin

1. Dòng khác biệt hiển thị hai giá trị kèm nguồn và thời điểm công bố. Ví dụ sổ cá nhân ghi 25/12, bản chung ghi 27/12. Bản chung có thể sai.
2. Chọn **Xem trong bài** để mở trình soạn thảo ở đoạn liên quan. Giữ một thanh nhỏ cho phép quay về đúng thẻ đối chiếu. Khi mở Ghi bài theo cách thông thường, giữ vị trí soạn cũ.
3. Chỉ đánh dấu tự động nếu trích đoạn còn khớp duy nhất với phiên bản đã so. Nếu có nhiều đoạn hoặc nội dung đã đổi, đưa ra danh sách để chọn. Không tự thay câu, nối hai hạn nộp trái nhau hoặc gửi sổ riêng lên AI.
4. Sau khi người dùng sửa, lưu cục bộ, cho hoàn tác và báo kết quả cũ đã hết hiệu lực. Phân biệt đã lưu trên máy và đã đồng bộ. Khi quay lại, giữ vị trí ý theo ID ổn định nếu có. Không dùng chỉ số của phiên bản cũ.
5. Nếu bài đã chia sẻ với phòng, nhắc rõ ai sẽ thấy thay đổi trước khi sửa. Khi mất quyền, bỏ tham chiếu nội dung phòng và giữ ghi chú cá nhân.

## Học từ các triển khai hiện có

- [Now in Android](https://github.com/android/nowinandroid/blob/main/app/src/main/kotlin/com/google/samples/apps/nowinandroid/ui/NiaAppState.kt) tập trung trạng thái điều hướng cấp ứng dụng. Áp dụng bằng cách tách điểm xuất phát khỏi tab đang xem, để Quay lại và Về sổ có ý nghĩa nhất quán.
- [Android về lưu trạng thái](https://developer.android.com/topic/libraries/architecture/saving-states) phân biệt trạng thái tương tác tạm thời và dữ liệu lâu dài. Chỉ lưu ID, vị trí và lựa chọn cần thiết. Room giữ bài và kết quả đã lưu.
- [Obsidian](https://help.obsidian.md/links) hỗ trợ liên kết đến tiêu đề và khối. Với NoteCraft, một ý đối chiếu cần dẫn tới đoạn cụ thể, kể cả khi phía trước vừa được chèn thêm văn bản.

## Cách kiểm chứng trước khi mở rộng

Cho sinh viên dùng hai phiên bản theo thứ tự đảo nhau với hai bài dài tương đương. Đề bài gồm ghi dở một câu, xem bài bạn, sửa một hạn nộp lệch, trở về câu cũ và hẹn ôn. Không hướng dẫn tên nút. Quan sát lúc họ phải tìm lại đoạn, hỏi đang sửa bản nào hoặc dùng Back liên tiếp.

| Chỉ số | Cách tính |
|---|---|
| Hoàn thành đúng | Số người sửa đúng bài, đúng đoạn và tiếp tục câu cũ không cần trợ giúp trên tổng số người thử |
| Gián đoạn | Trung vị thời gian từ khi mở khác biệt đến khi sửa đúng đoạn, cùng số lần quay lại nhầm |
| Lỗi nghiêm trọng | Mất chữ, sửa nhầm bản, lộ ghi chú riêng, nối trùng hoặc gắn lựa chọn vào phiên bản khác. Mỗi lỗi đều cần xử lý trước phát hành |
| Quay lại học | Trong nhóm đã hoàn tất buổi đầu, tỷ lệ quay lại viết hoặc ôn vào ngày 7 và ở buổi học tiếp theo. Tách nhóm chưa có buổi tiếp theo |

Chỉ đo với sự đồng ý. Không ghi nội dung bài, tên phòng, email hoặc văn bản AI vào telemetry. So sánh cùng loại máy và trạng thái nóng/lạnh. Đo thời gian từ chạm đến nội dung dùng được riêng với thời gian dựng khung hình. Không suy ra mức giữ chân từ số lần bấm tab.

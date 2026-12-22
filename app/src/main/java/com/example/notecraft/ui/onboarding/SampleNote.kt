package com.example.notecraft.ui.onboarding

/** Mục đích dùng app, chọn ở bước 2 của phần làm quen. */
enum class Purpose(val label: String, val hint: String) {
    STUDY("Học tập", "Ghi bài giảng, công thức và lịch ôn"),
    WORK("Làm việc", "Biên bản họp, kế hoạch và việc cần làm"),
    PERSONAL("Cá nhân", "Ý tưởng, nhật ký và danh sách"),
}

/** Ghi chú mẫu tạo cho tài khoản mới; phần ví dụ đổi theo [Purpose]. */
object SampleNote {
    const val TITLE = "Bắt đầu với NoteCraft"

    fun content(name: String, purpose: Purpose): String {
        // Tên do người dùng gõ: bỏ ký tự Markdown để không làm hỏng định dạng của ghi chú.
        val clean = name.replace(Regex("""[\\`*_\[\]<>#$~|\r\n]"""), "").trim()
        val greeting = if (clean.isEmpty()) "Chào bạn!" else "Chào $clean!"
        return "$greeting Đây là ghi chú mẫu, bạn có thể sửa hoặc xóa.\n\n" +
            example(purpose) + "\n\n" +
            "## Mẹo nhanh\n" +
            "- Nhấn **Ghi chú mới** ở màn danh sách để tạo ghi chú.\n" +
            "- Nhấn giữ một ghi chú để ghim, chuyển thư mục hoặc xóa."
    }

    private fun example(purpose: Purpose) = when (purpose) {
        Purpose.STUDY -> """
            ## Ví dụ: ghi bài Giải tích
            Đạo hàm của hàm số tại một điểm:

            $$ f'(x) = \lim_{h \to 0} \frac{f(x+h) - f(x)}{h} $$

            - [ ] Làm bài tập chương 1
            - [ ] Đặt lịch nhắc ôn cho ghi chú này
        """.trimIndent()
        Purpose.WORK -> """
            ## Ví dụ: biên bản họp
            **Mục tiêu:** thống nhất kế hoạch tuần này.

            | Việc | Người làm |
            |---|---|
            | Viết báo cáo | An |
            | Gửi khách hàng | Bình |

            - [ ] Gửi biên bản cho cả nhóm
        """.trimIndent()
        Purpose.PERSONAL -> """
            ## Ví dụ: kế hoạch cuối tuần
            - [ ] Đi chợ
            - [ ] Gọi về nhà
            - [ ] Đọc 20 trang sách

            > Ghi nhanh một ý tưởng trước khi quên.
        """.trimIndent()
    }
}

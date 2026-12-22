package com.example.notecraft.ui.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.notecraft.data.Folder
import com.example.notecraft.data.auth.AppUser
import com.example.notecraft.data.local.NoteEntity
import com.example.notecraft.data.sync.PhotoStatus
import com.example.notecraft.data.sync.SyncState
import com.example.notecraft.ui.chat.ChatMessage
import com.example.notecraft.ui.theme.NoteCraftTheme

/**
 * Xem một composable ở 3 cấu hình đã dùng khi audit UI:
 * điện thoại thường (412dp), màn hẹp (360dp) và cỡ chữ lớn (1.3x).
 */
@Preview(name = "Mặc định", group = "Cấu hình", widthDp = 412, showBackground = true, backgroundColor = 0xFFF8FAFC)
@Preview(name = "Màn hẹp 360dp", group = "Cấu hình", widthDp = 360, showBackground = true, backgroundColor = 0xFFF8FAFC)
@Preview(name = "Chữ 1.3x", group = "Cấu hình", widthDp = 412, fontScale = 1.3f, showBackground = true, backgroundColor = 0xFFF8FAFC)
annotation class ThemePreviews

/** Bọc nội dung preview trong theme của app, nền `background`. */
@Composable
fun PreviewSurface(padding: Dp = 16.dp, content: @Composable () -> Unit) {
    NoteCraftTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(Modifier.padding(padding)) { content() }
        }
    }
}

/** Dữ liệu giả cho preview; không đụng tới Room, mạng hay ViewModel. */
object PreviewData {
    private const val NOW = 1_797_000_000_000L   // mốc cố định để preview không đổi theo giờ máy

    val folders = listOf(
        Folder(id = "f1", name = "Giải tích", color = 5, count = 12),
        Folder(id = "f2", name = "Mạng máy tính", color = 0, count = 4),
        Folder(id = "f3", name = "Tiếng Anh chuyên ngành", color = 2, count = 0),
    )

    val noteWithMath = NoteEntity(
        id = "n1",
        title = "Đạo hàm và tích phân",
        content = "## Công thức\n\$\$\\int_a^b f(x)\\,dx = F(b) - F(a)\$\$\nĐịnh lý cơ bản của giải tích nối đạo hàm với tích phân.",
        folderId = "f1",
        pinned = true,
        updatedAt = NOW,
        reminderAt = NOW + 86_400_000L,
    )

    val notePlain = NoteEntity(
        id = "n2",
        title = "Mô hình OSI",
        content = "Bảy tầng: Vật lý, Liên kết dữ liệu, Mạng, Giao vận, Phiên, Trình diễn, Ứng dụng.",
        folderId = "f2",
        updatedAt = NOW - 3_600_000L,
    )

    val noteUntitled = NoteEntity(id = "n3", content = "Ghi nhanh: hỏi thầy về bài tập tuần 5.", updatedAt = NOW - 86_400_000L)

    val notes = listOf(noteWithMath, notePlain, noteUntitled)

    val user = AppUser(
        uid = "u1",
        name = "Nguyễn Văn A",
        email = "sinhvien@example.com",
        photoUrl = null,
        createdAt = NOW - 30L * 86_400_000L,
        lastLogin = NOW,
    )

    val syncOk = SyncState(lastSyncAt = NOW, photos = PhotoStatus(total = 5, synced = 5))
    val syncError = SyncState(error = "Không kết nối được máy chủ", photos = PhotoStatus(total = 3, synced = 1, issue = "2 ảnh chưa tải lên"))

    val chat = listOf(
        ChatMessage(1, fromUser = true, text = "Tạo mẫu ghi chú thảo luận"),
        ChatMessage(2, fromUser = false, text = "Đạo hàm đo **tốc độ thay đổi** của hàm số tại một điểm."),
        ChatMessage(3, fromUser = true, text = "Cho ví dụ"),
        ChatMessage(4, fromUser = false, text = "Không kết nối được máy chủ AI. Thử lại sau.", isError = true),
    )
}

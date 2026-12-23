package com.example.notecraft.ui.spaces

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** Màu nhận diện phòng: đủ đậm để chữ cái đầu đạt 4.5:1 trên nền cùng màu pha 16%. */
private val SpacePalette = listOf(
    Color(0xFF0067C2), // Xanh dương
    Color(0xFF1A6E6A), // Xanh ngọc
    Color(0xFF391C57), // Tím
    Color(0xFFA84400), // Cam
    Color(0xFF213183), // Xanh navy
    Color(0xFFA82A72), // Hồng
    Color(0xFF126B33), // Xanh lá
    Color(0xFF523410), // Nâu
)

internal fun spaceAccentColor(seed: String): Color {
    val idx = (seed.hashCode() and Int.MAX_VALUE) % SpacePalette.size
    return SpacePalette[idx]
}

internal fun initialLetter(name: String): String {
    val clean = name.trim()
    return clean.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
}

@Composable
internal fun InitialAvatar(
    name: String,
    seed: String,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier,
) {
    val accent = spaceAccentColor(seed)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initialLetter(name),
            color = accent,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.44f).sp,
            maxLines = 1,
        )
    }
}

@Composable
internal fun AvatarStack(
    items: List<Pair<String, String>>,
    maxVisible: Int = 3,
    size: Dp = 28.dp,
    modifier: Modifier = Modifier,
) {
    val shown = items.take(maxVisible)
    val overflow = (items.size - shown.size).coerceAtLeast(0)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        shown.forEachIndexed { index, (name, seed) ->
            val accent = spaceAccentColor(seed)
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.background),
                modifier = Modifier
                    .offset(x = (-6 * index).dp)
                    .size(size),
            ) {
                Box(
                    Modifier.background(accent.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = initialLetter(name),
                        color = accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = (size.value * 0.42f).sp,
                        maxLines = 1,
                    )
                }
            }
        }
        if (overflow > 0) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.background),
                modifier = Modifier
                    .offset(x = (-6 * shown.size).dp)
                    .size(size),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "+$overflow",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = (size.value * 0.36f).sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}

/**
 * Ba mức chia sẻ của ghi chú trong buổi. Mọi màn hình lấy tên và icon từ đây để
 * người dùng chỉ phải nhớ một bộ từ: Riêng tư · Chỉ góp tổng hợp · Chia sẻ phòng.
 */
internal enum class ShareMode(
    val id: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val description: String,
) {
    Private(
        "private", "Riêng tư", com.example.notecraft.ui.components.NcIcons.Private,
        "Chỉ bạn xem. Không đưa ghi chú vào bản tổng hợp mới.",
    ),
    Summary(
        "ai", "Chỉ góp tổng hợp", com.example.notecraft.ui.components.NcIcons.Summary,
        "Thư ký AI đọc văn bản để tổng hợp. Nhóm thấy tên bạn và các ý được tổng hợp, không mở được bản gốc, ảnh hay ghi âm.",
    ),
    Room(
        "room", "Chia sẻ phòng", com.example.notecraft.ui.components.NcIcons.People,
        "Thành viên có thể xem ghi chú và tệp đính kèm, bình luận, lưu bản sao và hỏi agent về nội dung này. Ghi chú được dùng để tổng hợp.",
    );

    companion object {
        fun of(id: String?): ShareMode = entries.firstOrNull { it.id == id } ?: Private
    }
}

/** Nhãn icon + chữ, thay cho emoji đặt đầu chuỗi. */
@Composable
internal fun IconLabel(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.labelLarge,
    fontWeight: FontWeight? = null,
    iconSize: Dp = 18.dp,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(
            icon,
            contentDescription = null,
            tint = if (color == Color.Unspecified) androidx.compose.material3.LocalContentColor.current else color,
            modifier = Modifier.size(iconSize),
        )
        androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
        Text(text, style = style, color = color, fontWeight = fontWeight)
    }
}

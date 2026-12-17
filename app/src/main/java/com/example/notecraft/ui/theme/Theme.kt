package com.example.notecraft.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.absoluteValue

val Slate50 = Color(0xFFF8FAFC)
val PureWhite = Color(0xFFFFFFFF)
val Slate100 = Color(0xFFF1F5F9)
val Slate200 = Color(0xFFE2E8F0)
val Slate500 = Color(0xFF64748B)
val Slate600 = Color(0xFF475569)
val Slate900 = Color(0xFF0F172A)

val Indigo600 = Color(0xFF4F46E5)
val Violet600 = Color(0xFF7C3AED)
val Indigo50 = Color(0xFFEEF2FF)
val Indigo900 = Color(0xFF312E81)

val Indigo = Indigo600
val IndigoDark = Indigo900
val Amber = Color(0xFFF59E0B)

/** Ngôi sao "đã ghim": đậm hơn Amber để đạt 3:1 với nền (WCAG 1.4.11). */
val PinnedTint = Color(0xFFD97706)

/**
 * Thang khoảng cách (lưới 4dp). Lề màn hình [lg], khoảng cách giữa thẻ [md], padding trong thẻ [lg].
 */
object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

private val categoryPalette = listOf(
    Color(0xFFEEF2FF) to Color(0xFF3730A3), // Indigo
    Color(0xFFECFDF5) to Color(0xFF065F46), // Emerald
    Color(0xFFFFFBEB) to Color(0xFF92400E), // Amber
    Color(0xFFFFF1F2) to Color(0xFF9F1239), // Rose
    Color(0xFFF0F9FF) to Color(0xFF075985), // Sky
    Color(0xFFF5F3FF) to Color(0xFF5B21B6), // Violet
)

/** Trả về cặp màu (nền, chữ) pastel ổn định cho từng tên danh mục. */
fun categoryColors(category: String): Pair<Color, Color> {
    val idx = category.trim().lowercase().hashCode().absoluteValue % categoryPalette.size
    return categoryPalette[idx]
}

/**
 * Bảng màu duy nhất của app: màn hình chỉ đọc màu qua MaterialTheme.colorScheme.
 * outline (viền ô nhập, nút outlined) đạt 4.5:1; outlineVariant chỉ dùng cho viền/đường kẻ trang trí.
 */
private val colors = lightColorScheme(
    primary = Indigo600,
    onPrimary = PureWhite,
    primaryContainer = Indigo50,
    onPrimaryContainer = Indigo900,
    secondary = Violet600,
    onSecondary = PureWhite,
    secondaryContainer = Color(0xFFF5F3FF),
    onSecondaryContainer = Color(0xFF4C1D95),
    background = Slate50,
    onBackground = Slate900,
    surface = Slate50,
    onSurface = Slate900,
    surfaceVariant = Slate100,
    onSurfaceVariant = Slate600,
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = PureWhite,
    surfaceContainer = Slate100,
    surfaceContainerHigh = Slate200,
    surfaceContainerHighest = Slate200,
    surfaceBright = PureWhite,
    outline = Slate500,
    outlineVariant = Slate200,
    error = Color(0xFFB91C1C),
    onError = PureWhite,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

/** Thang bo góc: tag 8 · chip/banner 12 · thẻ/nút 16 · thẻ lớn 20 · ô tìm kiếm/dialog 28. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val AppTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 30.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
    ),
)

/** App dùng giao diện sáng cố định để công thức LaTeX (chữ đen) luôn dễ đọc. */
@Composable
fun NoteCraftTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = colors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}

/** Một màu thư mục: [container] cho nền thẻ, [content] cho chữ và biểu tượng. */
data class FolderTone(val name: String, val container: Color, val content: Color)

/** Bảng màu thư mục (độ dài = FolderRepository.PALETTE_SIZE). Nền nhạt, chữ đậm đủ tương phản. */
val FolderPalette = listOf(
    FolderTone("Xanh lá", Color(0xFFE3F0E4), Color(0xFF2E6B34)),
    FolderTone("Hồng", Color(0xFFF8E3EA), Color(0xFFAD1F55)),
    FolderTone("Cam", Color(0xFFFCE8DC), Color(0xFFB93E0C)),
    FolderTone("Vàng", Color(0xFFFBF1D3), Color(0xFF8A5F00)),
    FolderTone("Xanh ngọc", Color(0xFFDDF1EE), Color(0xFF0F6E66)),
    FolderTone("Xanh dương", Color(0xFFE1ECFC), Color(0xFF1D4FC4)),
    FolderTone("Tím", Color(0xFFEEE8FC), Color(0xFF6A2BCB)),
    FolderTone("Xám", Color(0xFFEDF0F4), Color(0xFF475569)),
)

fun folderTone(index: Int): FolderTone = FolderPalette[index.mod(FolderPalette.size)]

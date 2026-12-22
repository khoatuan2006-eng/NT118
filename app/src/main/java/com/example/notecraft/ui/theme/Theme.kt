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

val PureWhite = Color(0xFFFFFFFF)

// Trung tính ấm (ngả vàng nâu), không dùng xám xanh.
private val WarmWhite = Color(0xFFF6F5F4)
private val WarmGray100 = Color(0xFFEDECEA)
private val WarmBorder = Color(0xFFE6E6E6)    // đen 10% trên nền trắng
private val WarmGray500 = Color(0xFF7A756F)   // viền ô nhập: đậm hơn #dddddd của bản thiết kế để đạt 3:1
private val WarmGray600 = Color(0xFF615D59)
private val WarmDark = Color(0xFF31302E)
private val Ink = Color(0xFF0D0D0D)           // đen 95% trên nền trắng

/** Xanh dương là màu bão hòa duy nhất của giao diện chính; các màu ngữ nghĩa bên dưới chỉ báo trạng thái. */
private val Blue = Color(0xFF0075DE)
private val BlueDeep = Color(0xFF005BAB)
private val BlueTint = Color(0xFFF2F9FF)
private val Navy = Color(0xFF213183)

/** Cặp Tint (nền pha loãng, biểu tượng) và Text (chữ nhỏ, đạt 4.5:1 trên nền pha loãng). */
val SuccessTint = Color(0xFF1AAE39)
val SuccessText = Color(0xFF126B33)
val WarningTint = Color(0xFFDD5B00)
val WarningText = Color(0xFFA84400)

/** Ngôi sao "đã ghim": đạt 3:1 với nền (WCAG 1.4.11). */
val PinnedTint = WarningTint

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

/**
 * Bảng màu duy nhất của app: màn hình chỉ đọc màu qua MaterialTheme.colorScheme.
 * outline (viền ô nhập, nút outlined) đạt 4.5:1; outlineVariant chỉ dùng cho viền/đường kẻ trang trí.
 */
private val colors = lightColorScheme(
    primary = Blue,
    onPrimary = PureWhite,
    primaryContainer = BlueTint,
    onPrimaryContainer = BlueDeep,
    secondary = Navy,
    onSecondary = PureWhite,
    secondaryContainer = WarmGray100,
    onSecondaryContainer = WarmDark,
    tertiary = Color(0xFF0F6E66),
    onTertiary = PureWhite,
    tertiaryContainer = Color(0xFFE3F4F3),
    onTertiaryContainer = Color(0xFF0F6E66),
    background = PureWhite,
    onBackground = Ink,
    surface = PureWhite,
    onSurface = Ink,
    surfaceVariant = WarmWhite,
    onSurfaceVariant = WarmGray600,
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = PureWhite,
    surfaceContainer = WarmWhite,
    surfaceContainerHigh = WarmWhite,
    surfaceContainerHighest = WarmGray100,
    surfaceBright = PureWhite,
    surfaceDim = WarmGray100,
    inverseSurface = WarmDark,
    inverseOnSurface = WarmWhite,
    inversePrimary = Color(0xFF62AEF0),
    outline = WarmGray500,
    outlineVariant = WarmBorder,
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
    FolderTone("Xám", Color(0xFFEDECEA), Color(0xFF615D59)),
)

fun folderTone(index: Int): FolderTone = FolderPalette[index.mod(FolderPalette.size)]

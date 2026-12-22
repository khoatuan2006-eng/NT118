package com.example.notecraft.ui.spaces

import com.example.notecraft.BuildConfig
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix

internal object SpaceInvite {
    private val origin = BuildConfig.SERVER_URL.trimEnd('/')
    private val code = Regex("[A-HJ-NP-Z2-9]{6}")
    private val label = Regex("""(?im)^\s*(?:•\s*)?Mã phòng:\s*([A-HJ-NP-Z2-9]{6})\s*$""")

    fun link(value: String) = if (origin.isEmpty()) "notecraft://join/$value" else "$origin/join#$value"

    fun parse(raw: String): String? {
        val text = raw.trim()
        val prefix = listOfNotNull("notecraft://join/", origin.takeIf { it.isNotEmpty() }?.plus("/join#"))
            .firstOrNull { text.startsWith(it, ignoreCase = true) }
        val value = when {
            prefix != null -> text.drop(prefix.length)
            '\n' in text -> label.findAll(text).singleOrNull()?.groupValues?.get(1) ?: return null
            else -> text.replace(" ", "").replace("-", "")
        }
        return value.uppercase().takeIf(code::matches)
    }

    fun matrix(value: String): BitMatrix = MultiFormatWriter().encode(
        link(value), BarcodeFormat.QR_CODE, 600, 600, mapOf(EncodeHintType.MARGIN to 4),
    )
}

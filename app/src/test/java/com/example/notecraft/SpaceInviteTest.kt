package com.example.notecraft

import com.example.notecraft.ui.spaces.SpaceInvite
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.*
import org.junit.Test

class SpaceInviteTest {
    @Test fun acceptsManualCodeAndPastedInvitation() {
        val code = "L2SHB6"
        listOf("l2s-hb6", "L2S HB6", "notecraft://join/L2SHB6", SpaceInvite.link(code),
            "Mời bạn tham gia phòng ABCDEF\n• Mã phòng: $code\n" + SpaceInvite.link(code)
        ).forEach { assertEquals(code, SpaceInvite.parse(it)) }
    }

    @Test fun rejectsUnrelatedCodes() {
        listOf("", "ABCDEF9", "ABC01I", "https://example.org/join#ABCDEF",
            "notecraft://join/ABCDEF?x", "https://example.org/ABCDEF", "Mã phòng: ABCDEF\nMã phòng: ABCDEG"
        ).forEach { assertNull(SpaceInvite.parse(it)) }
    }

    @Test fun QRDecodesToTheSameRoom() {
        val matrix = SpaceInvite.matrix("L2SHB6")
        val pixels = IntArray(matrix.width * matrix.height) {
            if (matrix[it % matrix.width, it / matrix.width]) 0xff101427.toInt() else -1
        }
        val source = RGBLuminanceSource(matrix.width, matrix.height, pixels)
        val text = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
        assertEquals("L2SHB6", SpaceInvite.parse(text))
    }
}

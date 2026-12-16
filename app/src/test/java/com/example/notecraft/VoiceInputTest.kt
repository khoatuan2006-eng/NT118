package com.example.notecraft

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.notecraft.ui.editor.insertSpeech
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceInputTest {
    @Test fun insertsAtCursor() {
        val field = TextFieldValue("Học.", TextRange(3)).insertSpeech(" toán ")
        assertEquals("Học toán.", field.text)
        assertEquals(TextRange(8), field.selection)
    }

    @Test fun replacesSelectionWithoutDisturbingMarkdown() {
        val field = TextFieldValue("**abc**", TextRange(5, 2))
        assertEquals("**Bài giảng**", field.insertSpeech("Bài giảng").text)
        assertEquals(field, field.insertSpeech(" "))
    }

    @Test fun separatesWords() {
        val field = TextFieldValue("Họcnhé", TextRange(3))
        assertEquals("Học toán nhé", field.insertSpeech("toán").text)
    }
}

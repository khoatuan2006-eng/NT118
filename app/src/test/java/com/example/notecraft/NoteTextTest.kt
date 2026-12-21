package com.example.notecraft

import com.example.notecraft.util.NoteText
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteTextTest {

    @Test
    fun importLayTieuDeTuDongDauTien() {
        val (title, content) = NoteText.parseImported("bai1.md", "# Đạo hàm\n\nNội dung")
        assertEquals("Đạo hàm", title)
        assertEquals("Nội dung", content)
    }

    @Test
    fun importKhongCoTieuDeThiDungTenFile() {
        val (title, content) = NoteText.parseImported("bai1.md", "Chỉ có nội dung")
        assertEquals("bai1", title)
        assertEquals("Chỉ có nội dung", content)
    }

    @Test
    fun xuatRoiNhapLaiGiuNguyenNoiDung() {
        val file = NoteText.toMarkdownFile("Tích phân", "Công thức: $$\\int_a^b f(x)dx$$")
        val (title, content) = NoteText.parseImported("x.md", file)
        assertEquals("Tích phân", title)
        assertEquals("Công thức: $$\\int_a^b f(x)dx$$", content)
    }

    @Test
    fun snippetBoKyHieuMarkdown() {
        assertEquals("Tiêu đề Ý một x^2", NoteText.snippet("## Tiêu đề\n- **Ý một**\n\n\$\$x^2\$\$"))
    }

    @Test
    fun snippetGiuNguyenKyHieuTrongCongThuc() {
        assertEquals(
            "Công thức \\int_a^b f(x)\\,dx = F(b) - F(a) Định lý cơ bản",
            NoteText.snippet("## Công thức\n\$\$\\int_a^b f(x)\\,dx = F(b) - F(a)\$\$\nĐịnh lý cơ bản"),
        )
        assertEquals("Chỉ số \$x_1 + a^*\$ và in nghiêng", NoteText.snippet("Chỉ số \$x_1 + a^*\$ và _in nghiêng_"))
    }

    @Test
    fun tenFileBoKyTuKhongHopLe() {
        assertEquals("a_b_c.md", NoteText.fileName("a/b:c"))
        assertEquals("ghi-chu.md", NoteText.fileName("  "))
    }

    @Test
    fun cardPreviewRutGonCongThucVaGiuChecklist() {
        val raw = "## Đạo hàm\n\$\$\\int_a^b f(x)\\,dx = F(b) - F(a)\$\$\n- [ ] Thiết kế màn hình\n- [x] Dựng server"
        assertEquals(
            "Đạo hàm\n∑ Công thức\n☐ Thiết kế màn hình\n☑ Dựng server",
            NoteText.cardPreview(raw),
        )
    }
}

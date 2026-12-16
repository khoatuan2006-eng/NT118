package com.example.notecraft

import com.example.notecraft.data.sync.photoNames
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class PhotoNamesTest {
    @Test fun onlyLocalAttachmentsAreSyncedOnce() {
        val name = "${UUID.randomUUID()}.jpg"
        val other = "${UUID.randomUUID()}.jpg"
        assertEquals(setOf(name), photoNames(listOf(
            "![Ảnh chụp](photos/$name)", "![](photos/$name)",
            "![ảnh](photos/../$other)", "![ảnh](https://other/photos/$other)",
            "[link](photos/$other)", "![](photos/invalid.jpg)",
        )))
    }
}

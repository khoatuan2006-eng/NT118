package com.example.notecraft

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test

class AiConnectionTest {
    @Test fun connectWithoutManualSetup() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("lan") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as NoteCraftApp
        runBlocking {
            val url = checkNotNull(app.container.ai.discover())
            check(app.container.server.url.value == url)
            check(app.container.ai.health().name == "NoteCraft")
        }
    }
}

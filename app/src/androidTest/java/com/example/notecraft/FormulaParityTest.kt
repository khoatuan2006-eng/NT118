package com.example.notecraft

import androidx.test.platform.app.InstrumentationRegistry
import com.example.notecraft.ai.FormulaEngine
import com.example.notecraft.ai.ParityTest
import org.junit.Test

class FormulaParityTest {
    @Test fun bundledModelMatchesReference() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val report = ParityTest.run(context, FormulaEngine.get(context))
        check("✗" !in report && "✓" in report) { report }
    }
}

package app.autohost.ui2.macro

import org.junit.Assert.assertEquals
import org.junit.Test

class RuleWordsTest {

    @Test
    fun `given a stored rule then it is said in the editor's words`() {
        assertEquals("Every day at a time: 07:30", RuleWords.of("time.daily", """{"time":"07:30"}"""))
        assertEquals("Charger plugged in", RuleWords.of("power.connected", "{}"))
    }

    @Test
    fun `given an app rule then no package name is said`() {
        assertEquals("An app is opened", RuleWords.of("app.entered", """{"package":"com.example.app"}"""))
    }

    @Test
    fun `given a rule the editor does not make then it is still listed`() {
        assertEquals("Another way of starting", RuleWords.of("task.chain", "not json"))
    }
}

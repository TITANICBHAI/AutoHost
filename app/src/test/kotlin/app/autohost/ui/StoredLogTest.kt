package app.autohost.ui

import app.autohost.core.data.db.RunEventEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** S09-13: a saved log reads the same as it did while the run was going. */
class StoredLogTest {

    private fun row(message: String, data: String? = null, level: String = "info") = RunEventEntity(
        runId = "r1", seq = 1, ts = 5L, level = level, message = message, dataJson = data,
    )

    private fun line(message: String, data: String? = null) = RunLog.row(StoredLog.event(row(message, data)))

    @Test fun `a saved step comes back as the step line`() {
        val step = line("step", """{"command":"tapOn","state":"failed","code":"NOT_FOUND"}""") as RunLog.Row.Step

        assertEquals("tapOn" to "failed", step.command to step.state)
    }

    @Test fun `a saved ending comes back as the last line`() {
        val ended = line("finished", """{"status":"SUCCEEDED"}""") as RunLog.Row.Ended

        assertEquals("SUCCEEDED", ended.status)
    }

    @Test fun `saved words stay words, even a word that is also a type`() {
        assertEquals("hello", (line("hello") as RunLog.Row.Said).text)
        assertEquals("finished", (line("finished") as RunLog.Row.Said).text)
    }

    @Test fun `a saved report nobody reads shows no line`() {
        assertNull(line("progress", """{"value":0.5}"""))
    }

    @Test fun `data that cannot be read leaves the words`() {
        assertEquals("step", (line("step", "not json") as RunLog.Row.Said).text)
    }
}

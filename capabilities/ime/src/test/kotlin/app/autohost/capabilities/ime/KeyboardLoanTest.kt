package app.autohost.capabilities.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLoanTest {

    private class FakeKeyboards(
        var own: String? = "ours",
        var current: String? = "theirs",
        var maySwitch: Boolean = true,
        var accepts: Boolean = true,
    ) : KeyboardLoan.Keyboards {
        val switches = mutableListOf<String>()
        override fun ownId() = own
        override fun currentId() = current
        override fun canSwitch() = maySwitch
        override fun switchTo(id: String): Boolean {
            if (!accepts) return false
            switches.add(id)
            current = id
            return true
        }
    }

    private fun loan(keyboards: FakeKeyboards, ready: () -> Boolean = { true }) = KeyboardLoan(keyboards, ready, pause = {})

    @Test fun `the keyboard is borrowed for the job and given back`() {
        val keyboards = FakeKeyboards()

        val during = loan(keyboards).use { keyboards.current!! }

        assertEquals("ours", during)
        assertEquals(listOf("ours", "theirs"), keyboards.switches)
    }

    @Test fun `it is given back when the job fails`() {
        val keyboards = FakeKeyboards()

        assertThrows(IllegalStateException::class.java) { loan(keyboards).use<String> { error("boom") } }

        assertEquals("theirs", keyboards.current)
    }

    @Test fun `a person who keeps AutoHost's keyboard chosen is left as they are`() {
        val keyboards = FakeKeyboards(current = "ours", maySwitch = false)

        assertEquals("done", loan(keyboards).use { "done" })
        assertTrue(keyboards.switches.isEmpty())
        assertTrue(loan(keyboards).available())
    }

    @Test fun `nothing runs when the keyboard is off, cannot be switched, or the one to give back is unknown`() {
        for (keyboards in listOf(
            FakeKeyboards(own = null),
            FakeKeyboards(maySwitch = false),
            FakeKeyboards(current = null),
            FakeKeyboards(accepts = false),
        )) {
            var ran = false
            assertNull(loan(keyboards).use { ran = true; "done" })
            assertFalse(ran)
            assertTrue(keyboards.switches.isEmpty())
        }
    }

    @Test fun `a keyboard that never starts is given back without running the job`() {
        val keyboards = FakeKeyboards()
        var ran = false

        assertNull(loan(keyboards, ready = { false }).use { ran = true; "done" })

        assertFalse(ran)
        assertEquals("theirs", keyboards.current)
    }
}

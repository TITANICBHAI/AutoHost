package app.autohost.capabilities.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** INT-K2: the two steps (switch the keyboard on, then choose it) are told apart from what the system reports. */
class ImeSetupTest {

    private val ours = "app.autohost"
    private val oursId = "app.autohost/app.autohost.capabilities.ime.AutoHostKeyboardService"
    private val other = "com.google.android.inputmethod.latin"
    private val otherId = "com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME"

    @Test fun `the keyboard in use is chosen`() {
        assertEquals(ImeSetup.State.CHOSEN, ImeSetup.state(listOf(other, ours), oursId, ours))
    }

    @Test fun `switched on while another keyboard is in use is on`() {
        assertEquals(ImeSetup.State.ON, ImeSetup.state(listOf(other, ours), otherId, ours))
    }

    @Test fun `a keyboard that was never switched on is not on, which is why the switcher could not show it`() {
        assertEquals(ImeSetup.State.NOT_ON, ImeSetup.state(listOf(other), otherId, ours))
    }

    @Test fun `nothing known means not on`() {
        assertEquals(ImeSetup.State.NOT_ON, ImeSetup.state(emptyList(), null, ours))
    }

    @Test fun `a package that only starts with ours is not ours`() {
        assertEquals(ImeSetup.State.NOT_ON, ImeSetup.state(listOf("app.autohost.other"), "app.autohost.other/x.Keyboard", ours))
    }

    @Test fun `chosen and on both count as switched on`() {
        assertTrue(ImeSetup.isOn(ImeSetup.State.CHOSEN))
        assertTrue(ImeSetup.isOn(ImeSetup.State.ON))
        assertFalse(ImeSetup.isOn(ImeSetup.State.NOT_ON))
    }
}

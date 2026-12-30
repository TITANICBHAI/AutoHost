package app.autohost.capabilities.a11y

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockScreenPolicyTest {

    @Test
    fun `the SIM PIN and PUK screens are never typed on`() {
        for (id in listOf("simPinEntry", "pukEntry", "keyguard_sim_pin_view", "keyguard_sim_puk_view")) {
            assertTrue(id, LockScreenPolicy.asksForTheSim { it == id })
        }
    }

    @Test
    fun `the phone's own PIN and password screens are`() {
        val own = setOf("keyguard_pin_view", "pinEntry", "keyguard_password_view", "passwordEntry", "key1", "key_enter")

        assertFalse(LockScreenPolicy.asksForTheSim { it in own })
    }
}

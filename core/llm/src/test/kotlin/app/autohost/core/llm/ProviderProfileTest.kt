package app.autohost.core.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** INT-V1 (ADR-106): the per-provider switch that lets pictures of the screen go to that provider. */
class ProviderProfileTest {

    private fun profile(id: String = "p1", sendScreenshots: Boolean = false) = ProviderProfile(
        id = id,
        label = "Provider",
        baseUrl = "https://api.example.com/v1",
        model = "m",
        sendScreenshots = sendScreenshots,
    )

    @Test
    fun `pictures of the screen are off unless the person turned them on`() {
        assertFalse(profile().sendScreenshots)
    }

    @Test
    fun `a profile saved before the switch existed loads with pictures off`() {
        val old = """{"id":"p1","label":"L","baseUrl":"https://api.example.com/v1","model":"m"}"""
        assertFalse(ProviderProfile.decode(old).sendScreenshots)
    }

    @Test
    fun `the switch survives a save and a load, one profile at a time`() {
        val back = ProviderProfile.decodeAll(ProviderProfile.encodeAll(listOf(profile("p1", true), profile("p2", false))))
        assertEquals(listOf(true, false), back.map { it.sendScreenshots })
    }

    @Test
    fun `turning the switch on changes nothing else about the profile`() {
        val off = profile()
        val on = off.copy(sendScreenshots = true)
        assertTrue(on.sendScreenshots)
        assertEquals(off, on.copy(sendScreenshots = false))
    }
}

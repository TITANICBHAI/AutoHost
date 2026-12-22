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

    // INT-L1 (ADR-113): the per-provider switch that lets Python scripts ask that model

    @Test
    fun `scripts may not use a model unless the person turned that on`() {
        assertFalse(profile().allowScripts)
    }

    @Test
    fun `a profile saved before the scripts switch existed loads with it off`() {
        val old = """{"id":"p1","label":"L","baseUrl":"https://api.example.com/v1","model":"m","sendScreenshots":true}"""
        val loaded = ProviderProfile.decode(old)
        assertFalse(loaded.allowScripts)
        assertTrue("the pictures switch it did have is kept", loaded.sendScreenshots)
    }

    @Test
    fun `the scripts switch survives a save and a load, one profile at a time`() {
        val back = ProviderProfile.decodeAll(
            ProviderProfile.encodeAll(listOf(profile("p1").copy(allowScripts = true), profile("p2"))),
        )
        assertEquals(listOf(true, false), back.map { it.allowScripts })
    }

    @Test
    fun `the scripts switch and the pictures switch do not move each other`() {
        val scripts = profile().copy(allowScripts = true)
        assertFalse(scripts.sendScreenshots)
        val both = scripts.copy(sendScreenshots = true)
        assertTrue(both.allowScripts)
        assertEquals(scripts, both.copy(sendScreenshots = false))
    }
}

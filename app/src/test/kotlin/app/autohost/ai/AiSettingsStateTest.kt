package app.autohost.ai

import app.autohost.core.llm.ProviderProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P14-06 (S32): the AI settings state — the master switch gates on the disclosure, profiles CRUD
 * refuses the reserved scope, the key is presence-only (never stored on the state), and the
 * screenshot / keep-transcripts / loopback switches default OFF.
 */
class AiSettingsStateTest {

    private class FakeKeys : AiSettingsState.KeyStore {
        val values = mutableMapOf<String, String>()
        override suspend fun put(profileId: String, value: String) {
            values[profileId] = value
        }

        override suspend fun delete(profileId: String) {
            values.remove(profileId)
        }

        override suspend fun has(profileId: String): Boolean = profileId in values
    }

    private fun tester(message: String = "reachable in 5 ms", ok: Boolean = true) =
        AiSettingsState.ConnectionTester { AiSettingsState.ConnectionTester.Result(ok, message) }

    private fun profile(id: String = "p1") = ProviderProfile(
        id = id, label = "P1", baseUrl = "https://api.example.com/v1", model = "m1",
    )

    private fun hydrated(keys: FakeKeys = FakeKeys(), tester: AiSettingsState.ConnectionTester = this.tester()): AiSettingsState =
        AiSettingsState(keys, tester).apply {
            hydrate(
                enabled = false,
                profiles = listOf(profile()),
                keepTranscripts = false,
                cleartextLoopback = false,
                keyPresence = emptyMap(),
                nowMs = 0L,
            )
        }

    @Test
    fun `given the master switch off when turned on then the disclosure is PENDING and nothing is enabled`() {
        val s = hydrated()
        s.setEnabled(true)
        assertTrue(s.model.disclosurePending)
        assertFalse(s.model.enabled)
    }

    @Test
    fun `given the disclosure accepted when accepted then enabled and the profile is stamped (§3 egressAcceptedAt)`() {
        val s = hydrated()
        s.setEnabled(true)
        s.acceptDisclosure(1_234_567L)
        assertTrue(s.model.enabled)
        assertFalse(s.model.disclosurePending)
        assertEquals(1_234_567L, s.model.profiles[0].egressAcceptedAtMs)
        // toggling off and on again is instant — the disclosure was already given once
        s.setEnabled(false)
        s.setEnabled(true)
        assertTrue(s.model.enabled)
        assertFalse(s.model.disclosurePending)
    }

    @Test
    fun `given the disclosure refused when declined then nothing turns on`() {
        val s = hydrated()
        s.setEnabled(true)
        s.declineDisclosure()
        assertFalse(s.model.enabled)
        assertFalse(s.model.disclosurePending)
    }

    @Test
    fun `given the disclosure accepted when a NEW profile is added then it inherits the acceptance`() {
        val s = hydrated()
        s.setEnabled(true)
        s.acceptDisclosure(1L)
        s.upsertProfile(profile(id = "p2"))
        assertEquals(1L, s.model.profiles.first { it.id == "p2" }.egressAcceptedAtMs)
    }

    @Test
    fun `given AI was switched on during an earlier visit when a model is added then it can run`() {
        val s = AiSettingsState(FakeKeys(), tester())
        s.hydrate(
            enabled = true,
            profiles = emptyList(),
            keepTranscripts = false,
            cleartextLoopback = false,
            keyPresence = emptyMap(),
            nowMs = 9L,
        )
        s.upsertProfile(profile(id = "p2"))
        assertEquals(9L, s.model.profiles.single().egressAcceptedAtMs)
    }

    @Test
    fun `every change reaches the flow the screen watches`() {
        val s = hydrated()
        s.setEnabled(true)
        assertEquals(true, s.changes.value.disclosurePending)
        s.acceptDisclosure(1L)
        assertEquals(true, s.changes.value.enabled)
    }

    @Test
    fun `given no acceptance yet when a profile is added then egress is null (cannot run)`() {
        val s = hydrated()
        s.upsertProfile(profile(id = "p2"))
        assertNull(s.model.profiles.first { it.id == "p2" }.egressAcceptedAtMs)
    }

    @Test
    fun `given the reserved host scope when upserted then refused (users cannot create __host__)`() {
        val s = hydrated()
        var threw = false
        try {
            s.upsertProfile(profile(id = ProviderProfile.HOST_SCOPE))
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun `given a key saved when inspected then only PRESENCE is recorded — the value never touches the state`() = runBlocking {
        val keys = FakeKeys()
        val s = hydrated(keys)
        s.saveKey("p1", "sk-super-secret-value")
        assertTrue(s.model.keyPresent["p1"] == true)
        assertEquals("sk-super-secret-value", keys.values["p1"]) // in the KEY STORE, not the state
        assertTrue(!s.model.toString().contains("sk-super-secret-value"))
        // the canary: the state can never leak what it never held
        assertTrue(!s.model.profiles.toString().contains("sk-super-secret-value"))
    }

    @Test
    fun `given a deleted profile when deleted then the key is deleted with it`() = runBlocking {
        val keys = FakeKeys()
        val s = hydrated(keys)
        s.saveKey("p1", "k1")
        s.deleteProfile("p1")
        assertTrue("p1" !in keys.values)
        assertTrue(s.model.keyPresent["p1"] == null)
        assertTrue(s.model.profiles.none { it.id == "p1" })
    }

    @Test
    fun `given the switches when flipped then screenshots and keep-transcripts and loopback default OFF but settable`() {
        val s = hydrated()
        assertFalse(s.model.keepTranscripts)
        assertFalse(s.model.cleartextLoopback)
        assertFalse(s.model.profiles[0].sendScreenshots)
        s.setScreenshots("p1", true)
        s.setKeepTranscripts(true)
        s.setCleartextLoopback(true)
        assertTrue(s.model.profiles[0].sendScreenshots)
        assertTrue(s.model.keepTranscripts)
        assertTrue(s.model.cleartextLoopback)
    }

    // --- INT-V3 (ADR-106): the pictures switch is the profile's own field, one per model ---

    @Test
    fun `the pictures switch is per model and turning it on or off touches no other profile`() {
        val s = hydrated()
        s.upsertProfile(profile(id = "p2"))
        s.setScreenshots("p2", true)
        assertFalse(s.model.profiles.first { it.id == "p1" }.sendScreenshots)
        assertTrue(s.model.profiles.first { it.id == "p2" }.sendScreenshots)
        s.setScreenshots("p2", false)
        assertFalse(s.model.profiles.first { it.id == "p2" }.sendScreenshots)
    }

    @Test
    fun `the pictures switch is separate from the text consent in both directions`() {
        val s = hydrated()
        s.setScreenshots("p1", true)
        assertNull(s.model.profiles[0].egressAcceptedAtMs) // pictures on does not count as the text disclosure
        s.setEnabled(true)
        s.acceptDisclosure(5L)
        assertTrue(s.model.profiles[0].sendScreenshots) // and accepting the text disclosure leaves the pictures switch as it was
        s.setScreenshots("p1", false)
        s.setEnabled(true)
        assertEquals(5L, s.model.profiles[0].egressAcceptedAtMs)
        assertFalse(s.model.profiles[0].sendScreenshots)
    }

    @Test
    fun `adding a provider again puts its pictures switch back to off`() {
        val s = hydrated()
        s.setScreenshots("p1", true)
        s.upsertProfile(profile(id = "p1"))
        assertFalse(s.model.profiles.first { it.id == "p1" }.sendScreenshots)
    }

    @Test
    fun `a switch for no provider changes nothing and a deleted provider takes its switch with it`() = runBlocking {
        val s = hydrated()
        s.setScreenshots("nobody", true)
        assertEquals(listOf("p1"), s.model.profiles.map { it.id })
        assertFalse(s.model.profiles[0].sendScreenshots)
        s.setScreenshots("p1", true)
        s.deleteProfile("p1")
        assertTrue(s.model.profiles.isEmpty())
        s.upsertProfile(profile(id = "p1"))
        assertFalse(s.model.profiles[0].sendScreenshots)
    }

    // --- INT-L1 (ADR-113): the scripts switch is the profile's own field, and only one model can have it ---

    @Test
    fun `scripts may not use any model until the person turns that on`() {
        val s = hydrated()
        s.upsertProfile(profile(id = "p2"))
        assertTrue(s.model.profiles.none { it.allowScripts })
    }

    @Test
    fun `turning the scripts switch on for one model turns it off for the others`() {
        val s = hydrated()
        s.upsertProfile(profile(id = "p2"))
        s.setScripts("p1", true)
        assertEquals(listOf("p1"), s.model.profiles.filter { it.allowScripts }.map { it.id })
        s.setScripts("p2", true)
        assertEquals(listOf("p2"), s.model.profiles.filter { it.allowScripts }.map { it.id })
    }

    @Test
    fun `turning the scripts switch off touches no other model`() {
        val s = hydrated()
        s.upsertProfile(profile(id = "p2"))
        s.setScripts("p2", true)
        s.setScripts("p1", false)
        assertEquals(listOf("p2"), s.model.profiles.filter { it.allowScripts }.map { it.id })
        s.setScripts("p2", false)
        assertTrue(s.model.profiles.none { it.allowScripts })
    }

    @Test
    fun `the scripts switch is separate from the pictures switch and the text consent`() {
        val s = hydrated()
        s.setScreenshots("p1", true)
        s.setScripts("p1", true)
        assertTrue(s.model.profiles[0].sendScreenshots)
        assertNull(s.model.profiles[0].egressAcceptedAtMs) // scripts on does not count as the text disclosure
        s.setScripts("p1", false)
        assertTrue("the pictures switch is as it was", s.model.profiles[0].sendScreenshots)
        s.setEnabled(true)
        s.acceptDisclosure(7L)
        assertFalse("accepting the text disclosure does not turn scripts on", s.model.profiles[0].allowScripts)
    }

    @Test
    fun `a scripts switch for no model changes nothing and a deleted model takes its switch with it`() = runBlocking {
        val s = hydrated()
        s.setScripts("nobody", true)
        assertTrue(s.model.profiles.none { it.allowScripts })
        s.setScripts("p1", true)
        s.deleteProfile("p1")
        assertTrue(s.model.profiles.isEmpty())
        s.upsertProfile(profile(id = "p1"))
        assertFalse(s.model.profiles[0].allowScripts)
    }

    @Test
    fun `given test connection when run then only the reachability verdict is stored (no key, no prompt)`() = runBlocking {
        val s = hydrated(tester = tester(message = "reachable in 5 ms"))
        s.testConnection("p1")
        val result = s.model.lastTest["p1"]!!
        assertTrue(result.ok)
        assertEquals("reachable in 5 ms", result.message)
        assertTrue(!s.model.toString().contains("sk-"))
    }

    @Test
    fun `given a new model when added with its key then the key is saved with it`() = runBlocking {
        val keys = FakeKeys()
        val s = hydrated(keys = keys)
        s.addProfile(profile("p2"), "  sk-test-key  ")
        assertEquals("sk-test-key", keys.values["p2"])
        assertEquals(true, s.model.keyPresent["p2"])
        assertTrue(!s.model.toString().contains("sk-test-key"))
    }

    @Test
    fun `given a new model when added without a key then no key is saved`() = runBlocking {
        val keys = FakeKeys()
        val s = hydrated(keys = keys)
        s.addProfile(profile("p3"), "   ")
        assertTrue(s.model.profiles.any { it.id == "p3" })
        assertFalse("p3" in keys.values)
        assertNull(s.model.keyPresent["p3"])
    }

    @Test
    fun `given a failing connection when tested then the mapped reason shows`() = runBlocking {
        val s = hydrated(tester = tester(message = "the provider rejected the key (401/403)", ok = false))
        s.testConnection("p1")
        assertFalse(s.model.lastTest["p1"]!!.ok)
        assertTrue(s.model.lastTest["p1"]!!.message.contains("401"))
    }
}

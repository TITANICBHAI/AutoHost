package app.autohost

import androidx.test.core.app.ApplicationProvider
import app.autohost.ai.AppProfileStore
import app.autohost.core.llm.ProviderProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * INT-L0: the AI facts the Agent tab and the agent's start check read used to stay blank until the AI settings screen had been
 * opened, so after a restart the chat said AI was off. They are read from the saved settings when the app starts; this runs that
 * read directly, after saving what the AI settings screen would have saved. SDK 35 for the same reason as [LaunchSmokeTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AiFactsAtStartTest {

    private val app: AutoHostApp get() = ApplicationProvider.getApplicationContext<AutoHostApp>()

    private val profile = ProviderProfile(id = "p1", label = "P1", baseUrl = "https://api.example.com/v1", model = "m1")

    @Test fun `the saved master switch and model give the AI facts without opening AI settings`() {
        val graph = app.graph
        runBlocking {
            graph.data.settings.setBool(AppProfileStore.SETTING_ENABLED, true)
            graph.data.settings.setString(AppProfileStore.SETTING_PROVIDERS, ProviderProfile.encodeAll(listOf(profile)))
            graph.loadAiFactsFromSettings()
        }
        assertTrue("the saved master switch is read", graph.aiFacts.enabled)
        assertTrue("a model with an https address passes the address rules", graph.aiFacts.anyUrlOk)
        assertFalse("no key was saved, so no model is ready", graph.aiFacts.anyProfileReady)
    }

    @Test fun `with nothing saved every AI fact stays off`() {
        val graph = app.graph
        runBlocking { graph.loadAiFactsFromSettings() }
        assertFalse(graph.aiFacts.enabled)
        assertFalse(graph.aiFacts.anyProfileReady)
        assertFalse(graph.aiFacts.anyUrlOk)
        assertFalse(graph.aiFacts.scriptsModelReady)
    }

    @Test fun `a model scripts may use is not ready for scripts until its key is saved`() {
        // INT-L1: the saved key needs the Android keystore, which this test does not use, so only the "no key" side is pinned here.
        val graph = app.graph
        val forScripts = profile.copy(egressAcceptedAtMs = 1L, allowScripts = true)
        runBlocking {
            graph.data.settings.setBool(AppProfileStore.SETTING_ENABLED, true)
            graph.data.settings.setString(AppProfileStore.SETTING_PROVIDERS, ProviderProfile.encodeAll(listOf(forScripts)))
            graph.loadAiFactsFromSettings()
        }
        assertTrue(graph.aiFacts.enabled)
        assertTrue(graph.aiFacts.anyUrlOk)
        assertFalse("no key was saved", graph.aiFacts.scriptsModelReady)
    }
}

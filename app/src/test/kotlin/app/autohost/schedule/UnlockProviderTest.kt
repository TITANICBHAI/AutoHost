package app.autohost.schedule

import app.autohost.core.broker.CallContext
import app.autohost.core.engine.orchestrator.ScreenPort
import app.autohost.core.engine.orchestrator.ScreenReady
import app.autohost.core.engine.orchestrator.UnlockPin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockProviderTest {

    private class SwipeLock(private val opens: Boolean = true) : ScreenPort {
        var isLocked = true
        val rests = mutableListOf<Boolean>()

        override fun screenOn() = true

        override fun locked() = isLocked

        override fun secure() = !opens

        override fun wake() = Unit

        override fun swipeUp() {
            if (opens) isLocked = false
        }

        override fun typePin(pin: String) = false

        override fun rest(lockAgain: Boolean) {
            rests += lockAgain
        }
    }

    private object NoPin : UnlockPin {
        override fun pin(): String? = null

        override fun trying() = Unit

        override fun settled() = Unit
    }

    private val runEnd = CompletableDeferred<String>()
    private var waitedFor: String? = null

    // Unconfined: the code after the run's end happens inside complete(), so the test needs no waiting.
    private fun provider(screen: SwipeLock, serviceOn: Boolean = true) =
        UnlockProvider(ScreenReady(screen, NoPin), { serviceOn }, CoroutineScope(Dispatchers.Unconfined)) { runId ->
            waitedFor = runId
            runEnd.await()
        }

    private val context = CallContext("run-1", "app.autohost.macro.x", null, emptyMap(), 0L)

    private fun lockAgain(value: Boolean): JsonObject = buildJsonObject { put("lock_again", value) }

    @Test
    fun `the phone is opened and locked again when the run that asked ends`() = runBlocking {
        val screen = SwipeLock()

        val result = provider(screen).invoke(context, "open", JsonObject(emptyMap()))

        assertTrue(result.ok)
        assertEquals("run-1", waitedFor)
        assertEquals(emptyList<Boolean>(), screen.rests)
        runEnd.complete("run-1")
        assertEquals(listOf(true), screen.rests)
    }

    @Test
    fun `a run that asks to leave the phone open gets the screen let go without locking`() = runBlocking {
        val screen = SwipeLock()

        provider(screen).invoke(context, "open", lockAgain(false))
        runEnd.complete("run-1")

        assertEquals(listOf(false), screen.rests)
    }

    @Test
    fun `a lock that does not open says why`() = runBlocking {
        val screen = SwipeLock(opens = false)

        val result = provider(screen).invoke(context, "open", JsonObject(emptyMap()))

        assertEquals("SECURE_LOCK", result.error?.reason)
        assertNull(waitedFor)
    }

    @Test
    fun `with the accessibility service off nothing is tried`() = runBlocking {
        val screen = SwipeLock()

        val result = provider(screen, serviceOn = false).invoke(context, "open", JsonObject(emptyMap()))

        assertEquals("A11Y_SERVICE_OFF", result.error?.reason)
        assertTrue(screen.isLocked)
    }

    @Test
    fun `there is one method and it needs its own permission`() {
        val provider = provider(SwipeLock())

        assertEquals("device.unlock", provider.permissionFor("open", JsonObject(emptyMap())))
        assertNull(provider.permissionFor("pin", JsonObject(emptyMap())))
    }
}

package app.autohost.capabilities.notifications

import app.autohost.core.common.FakeClock
import app.autohost.core.broker.CallContext
import app.autohost.core.model.Availability
import app.autohost.core.model.Envelope
import app.autohost.core.model.ErrorCode
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationAccessPolicyTest {

    @Test
    fun `parses the system setting format`() {
        val setting = "app.autohost/app.autohost.capabilities.notifications.AutoHostNotificationListener:com.other/com.other.Listener"
        val components = NotificationAccessPolicy.enabledComponents(setting)
        assertEquals(2, components.size)
        assertEquals("app.autohost", components[0].pkg)
        assertTrue(NotificationAccessPolicy.isEnabledFor(setting, "app.autohost", "AutoHostNotificationListener"))
        assertFalse(NotificationAccessPolicy.isEnabled(setting, "app.autohost", "app.autohost.OtherListener"))
    }

    @Test
    fun `blank and malformed settings are disabled`() {
        assertFalse(NotificationAccessPolicy.isEnabledFor(null, "app.autohost", "AutoHostNotificationListener"))
        assertFalse(NotificationAccessPolicy.isEnabledFor("", "app.autohost", "AutoHostNotificationListener"))
        assertFalse(NotificationAccessPolicy.isEnabledFor("::", "app.autohost", "AutoHostNotificationListener"))
        assertFalse(NotificationAccessPolicy.isEnabledFor("just-a-package", "app.autohost", "X"))
    }
}

/** Provider behaviour against a stubbed bridge (fake, not a mock of our own classes). */
class NotificationsProviderTest {

    // wait_for polls `clock.monotonicMs() < deadline`; a frozen clock never reaches the deadline and the test hangs
    // (the C-02/C-03 lesson). Every reading moves this one forward, so the 400 ms timeout is reached in a few polls.
    private val clock = FakeClock(autoAdvancePerReadMs = 100)

    private fun ctx(packages: Set<String>? = null) = CallContext(
        runId = "r", taskId = "t", profileId = null,
        grants = if (packages == null) emptyMap() else mapOf(
            "device.notifications" to buildJsonObject {
                put("packages", kotlinx.serialization.json.JsonArray(packages.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            },
        ),
        nowMs = clock.nowMs(),
    )

    private fun seed(vararg items: NotificationBridge.Active) {
        NotificationBridge.init(clock)
        NotificationBridge.resetForTest(items.toList())
    }

    private fun item(
        key: String,
        pkg: String,
        title: String = "Hello",
        text: String = "World",
        postedAtMs: Long = 1,
        bigText: String = "",
    ) =
        NotificationBridge.Active(
            key = key, pkg = pkg, title = title, text = text, subtext = "", bigText = bigText,
            postedAtMs = postedAtMs, ongoing = false, actions = listOf(NotificationBridge.Action(0, "Open")),
        )

    private fun waitFor(provider: NotificationsProvider, args: JsonObject): Envelope =
        runBlocking { provider.invoke(ctx(), "wait_for", args) }

    @Test
    fun `availability is honest about the listener connection`() {
        val provider = NotificationsProvider(clock, access = { true })
        assertEquals(Availability.Available, provider.availability(app.autohost.core.broker.DeviceEnv(sdkInt = 29)))
        val off = NotificationsProvider(clock, access = { false })
        val needs = off.availability(app.autohost.core.broker.DeviceEnv(sdkInt = 29))
        assertTrue(needs is Availability.NeedsSetup)
        assertEquals("OPEN_NOTIFICATION_LISTENER_SETTINGS", (needs as Availability.NeedsSetup).fixAction)
    }

    @Test
    fun `list returns scoped items only`() = runBlocking {
        seed(item("a", "com.mail"), item("b", "com.chat"))
        val provider = NotificationsProvider(clock, access = { true })
        val all = provider.invoke(ctx(), "list", JsonObject(emptyMap()))
        assertEquals(2, ((all.result as JsonObject)["count"])?.jsonPrimitive?.content?.toInt())
        val scoped = provider.invoke(
            ctx(packages = setOf("com.chat")), "list", JsonObject(emptyMap()),
        )
        val rows = ((scoped.result as JsonObject)["notifications"] as kotlinx.serialization.json.JsonArray)
            .map { it.jsonObject }
        assertEquals(1, rows.size)
        assertEquals("com.chat", rows[0]["package"]?.jsonPrimitive?.content)
    }

    @Test
    fun `read of an out-of-scope notification is NOT_FOUND`() = runBlocking {
        seed(item("a", "com.mail"))
        val provider = NotificationsProvider(clock, access = { true })
        val result = provider.invoke(
            ctx(packages = setOf("com.chat")), "read",
            buildJsonObject { put("id", "a") },
        )
        assertEquals(false, result.ok)
        assertEquals(ErrorCode.NOT_FOUND.name, result.error?.code)
    }

    @Test
    fun `press sends through the handler slot`() = runBlocking {
        seed(item("a", "com.mail"))
        var pressed: Pair<String, Int>? = null
        AutoHostNotificationListenerHandlers.press = { key, index -> pressed = key to index; true }
        val provider = NotificationsProvider(clock, access = { true })
        val result = provider.invoke(
            ctx(), "press", buildJsonObject { put("id", "a"); put("action", "Open") },
        )
        assertEquals(true, ((result.result as JsonObject)["sent"])?.jsonPrimitive?.content?.toBoolean())
        assertEquals("a" to 0, pressed)
        AutoHostNotificationListenerHandlers.press = null
    }

    @Test
    fun `wait_for times out honestly when nothing matches`() = runBlocking {
        seed()
        val provider = NotificationsProvider(clock, access = { true })
        val result = provider.invoke(
            ctx(), "wait_for", buildJsonObject { put("timeout_ms", 400); put("title_regex", "nope") },
        )
        assertEquals(false, result.ok)
        assertEquals(ErrorCode.TIMEOUT.name, result.error?.code)
    }

    @Test
    fun `wait_for finds a matching notification immediately`() = runBlocking {
        seed(item("late", "com.mail", title = "Invoice due"))
        val provider = NotificationsProvider(clock, access = { true })
        val result = provider.invoke(
            ctx(), "wait_for", buildJsonObject { put("timeout_ms", 1000); put("title_regex", "Invoice") },
        )
        assertEquals(true, ((result.result as JsonObject)["found"])?.jsonPrimitive?.content?.toBoolean())
        assertNull(result.error)
    }

    // --- INT-N6a: plain words and "only what arrived after" --------------------------------------------------------

    @Test
    fun `wait_for matches plain words in the title the text or the expanded text in any case`() {
        seed(item("a", "com.gem", title = "Your VIDEO is ready", text = "Tap to watch", bigText = "Created from your script"))
        val provider = NotificationsProvider(clock, access = { true })
        for (words in listOf("video is ready", "TAP TO", "from your script")) {
            val result = waitFor(provider, buildJsonObject { put("timeout_ms", 1000); put("contains", words) })
            assertTrue("'$words' should match", result.ok)
            assertEquals("a", (result.result as JsonObject)["notification"]!!.jsonObject["id"]?.jsonPrimitive?.content)
        }
    }

    @Test
    fun `wait_for treats the words as text, not as a pattern`() {
        seed(item("a", "com.gem", title = "Video (1) ready"))
        val provider = NotificationsProvider(clock, access = { true })
        assertTrue(waitFor(provider, buildJsonObject { put("timeout_ms", 1000); put("contains", "(1)") }).ok)
        val none = waitFor(provider, buildJsonObject { put("timeout_ms", 400); put("contains", "Video.*ready") })
        assertEquals(ErrorCode.TIMEOUT.name, none.error?.code)
    }

    @Test
    fun `wait_for with since_ms ignores a notification that was already there`() {
        val provider = NotificationsProvider(clock, access = { true })
        seed(item("old", "com.gem", title = "Video ready", postedAtMs = 1_000))
        val stale = waitFor(provider, buildJsonObject { put("timeout_ms", 400); put("contains", "ready"); put("since_ms", 2_000) })
        assertFalse("yesterday's notification must not satisfy today's wait", stale.ok)
        assertEquals(ErrorCode.TIMEOUT.name, stale.error?.code)

        seed(item("old", "com.gem", title = "Video ready", postedAtMs = 1_000), item("new", "com.gem", title = "Video ready", postedAtMs = 2_000))
        val fresh = waitFor(provider, buildJsonObject { put("timeout_ms", 1000); put("contains", "ready"); put("since_ms", 2_000) })
        assertTrue("a notification posted at the moment the wait began counts", fresh.ok)
        assertEquals("new", (fresh.result as JsonObject)["notification"]!!.jsonObject["id"]?.jsonPrimitive?.content)
    }

    @Test
    fun `wait_for with words and an app never returns another app's notification`() {
        seed(item("x", "com.other", title = "Video ready"), item("y", "com.gem", title = "Weekly news"))
        val provider = NotificationsProvider(clock, access = { true })
        val result = waitFor(
            provider,
            buildJsonObject { put("timeout_ms", 400); put("package", "com.gem"); put("contains", "video") },
        )
        assertEquals(ErrorCode.TIMEOUT.name, result.error?.code)
    }

    @Test
    fun `wait_for with blank or null words does not filter`() {
        seed(item("a", "com.gem", title = "Anything"))
        val provider = NotificationsProvider(clock, access = { true })
        assertTrue(waitFor(provider, buildJsonObject { put("timeout_ms", 1000); put("contains", "  ") }).ok)
        assertTrue(waitFor(provider, buildJsonObject { put("timeout_ms", 1000); put("contains", JsonNull) }).ok)
    }
}

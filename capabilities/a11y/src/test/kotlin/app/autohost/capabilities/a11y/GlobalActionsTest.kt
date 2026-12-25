package app.autohost.capabilities.a11y

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INT-N0: the keys the flow parser, the capability spec and the Python SDK promise for `device.ui.press` are the keys the
 * phone side knows. Until this change lock, power_dialog and enter were promised everywhere and refused as "unknown key"
 * on a phone, so a macro that pressed Enter failed.
 */
class GlobalActionsTest {

    /** The frozen spec's `device.ui.press` key list (its bundled broker resource copy, like [ProviderConformanceTest]). */
    private fun specKeys(): Set<String> {
        val text = javaClass.classLoader!!
            .getResourceAsStream("autohost/capability-specs-w1.json")!!
            .readBytes().decodeToString()
        val deviceUi = Json.parseToJsonElement(text).jsonObject["capabilities"]!!.jsonArray
            .map { it.jsonObject }
            .single { it["id"]!!.jsonPrimitive.content == "device.ui" }
        val press = deviceUi["methods"]!!.jsonArray
            .map { it.jsonObject }
            .single { it["name"]!!.jsonPrimitive.content == "press" }
        val keyParam = press["params"]!!.jsonObject["key"]!!.jsonPrimitive.content
        return keyParam.trim('\'').split('|').toSet()
    }

    @Test fun `the phone side knows exactly the keys the spec promises`() {
        assertEquals(specKeys(), GlobalActions.known())
    }

    @Test fun `each global key maps to its own framework action`() {
        // the numbers are the platform's GLOBAL_ACTION_* values: BACK 1, HOME 2, RECENTS 3, NOTIFICATIONS 4,
        // QUICK_SETTINGS 5, POWER_DIALOG 6, LOCK_SCREEN 8
        assertEquals(1, GlobalActions.actionFor("back"))
        assertEquals(2, GlobalActions.actionFor("home"))
        assertEquals(3, GlobalActions.actionFor("recents"))
        assertEquals(4, GlobalActions.actionFor("notifications"))
        assertEquals(5, GlobalActions.actionFor("quick_settings"))
        assertEquals(6, GlobalActions.actionFor("power_dialog"))
        assertEquals(8, GlobalActions.actionFor("lock"))
    }

    @Test fun `enter is a field action rather than a global action and an unknown key maps to nothing`() {
        assertNull(GlobalActions.actionFor("enter"))
        assertNull(GlobalActions.actionFor("nuclear"))
    }

    @Test fun `no two global keys share one framework action`() {
        val ids = GlobalActions.known().mapNotNull { GlobalActions.actionFor(it) }
        assertTrue(ids.isNotEmpty())
        assertEquals(ids.size, ids.toSet().size)
    }
}

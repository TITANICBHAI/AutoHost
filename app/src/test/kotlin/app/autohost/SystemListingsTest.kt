package app.autohost

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * INT-K1: Android only lists an app on its own settings screens (Notification access, Manage keyboards) when the
 * service carries the right permission. The notification listener was declared without it, so the person opened the
 * list and AutoHost was not there. This pins the declaration so it cannot drift again; a real phone is the only place
 * the list itself can be seen.
 */
class SystemListingsTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        error("repo file not found from ${System.getProperty("user.dir")}: $relative")
    }

    private val manifest = repoFile("app/src/main/AndroidManifest.xml").readText()

    /** The text of the one `<service>` element whose name is [className]. */
    private fun serviceBlock(className: String): String {
        val at = manifest.indexOf("android:name=\"$className\"")
        check(at >= 0) { "service $className is not declared in the app manifest" }
        val open = manifest.lastIndexOf("<service", at)
        val close = manifest.indexOf("</service>", at)
        check(open >= 0 && close > open) { "service $className is not a complete element" }
        return manifest.substring(open, close)
    }

    private val listener = "app.autohost.capabilities.notifications.AutoHostNotificationListener"

    @Test
    fun `the notification listener requires the permission Android looks for before it lists the app`() {
        val block = serviceBlock(listener)
        assertTrue(
            "without BIND_NOTIFICATION_LISTENER_SERVICE the Notification access screen skips the app",
            block.contains("android:permission=\"android.permission.BIND_NOTIFICATION_LISTENER_SERVICE\""),
        )
        assertTrue(
            "the listener must answer the listener action",
            block.contains("<action android:name=\"android.service.notification.NotificationListenerService\" />"),
        )
    }

    @Test
    fun `the notification listener is listed under the app name and can be bound by the system`() {
        val block = serviceBlock(listener)
        assertTrue("the entry should read as the app, not as a technical name", block.contains("android:label=\"@string/app_name\""))
        assertTrue("the system binds it from another process", block.contains("android:exported=\"true\""))
    }
}

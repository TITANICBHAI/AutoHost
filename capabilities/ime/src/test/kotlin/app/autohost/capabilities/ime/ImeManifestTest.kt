package app.autohost.capabilities.ime

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * INT-K2: Android lists a keyboard under Manage keyboards only when its service has the permission, the keyboard action
 * and the `android.view.im` description. A phone is the only place the list itself can be seen; this pins the declaration
 * so it cannot drift.
 */
class ImeManifestTest {

    private fun moduleFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val direct = File(dir, relative)
            if (direct.exists()) return direct
            val inModule = File(dir, "capabilities/ime/$relative")
            if (inModule.exists()) return inModule
            dir = dir.parentFile
        }
        error("module file not found from ${System.getProperty("user.dir")}: $relative")
    }

    private val manifest = moduleFile("src/main/AndroidManifest.xml").readText()

    @Test fun `the keyboard service has the permission and the action Android lists keyboards by`() {
        assertTrue(manifest.contains("android:permission=\"android.permission.BIND_INPUT_METHOD\""))
        assertTrue(manifest.contains("<action android:name=\"android.view.InputMethod\" />"))
        assertTrue(manifest.contains("android:exported=\"true\""))
    }

    @Test fun `the keyboard is described by an input-method file that exists`() {
        assertTrue(manifest.contains("android:name=\"android.view.im\""))
        assertTrue(manifest.contains("android:resource=\"@xml/method\""))
        val method = moduleFile("src/main/res/xml/method.xml").readText()
        assertTrue(method.contains("<input-method"))
        assertTrue("a keyboard needs a subtype to appear in the switcher", method.contains("<subtype"))
    }

    @Test fun `the words on the keyboard bar are defined`() {
        val strings = moduleFile("src/main/res/values/strings.xml").readText()
        for (name in listOf("ime_label", "ime_bar_text", "ime_bar_switch")) {
            assertTrue("$name must be in strings.xml", strings.contains("name=\"$name\""))
        }
    }
}

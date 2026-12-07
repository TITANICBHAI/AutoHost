package app.autohost.agent

import app.autohost.core.llm.ChatImage
import app.autohost.core.llm.ProviderProfile
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** INT-V3 (ADR-106): when a picture of the screen may be sent, how big it may be, and which files the reader may touch. */
class PictureRulesTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun model(pictures: Boolean = false, consent: Long? = null) = ProviderProfile(
        id = "p1", label = "P1", baseUrl = "https://api.example.com/v1", model = "m1",
        egressAcceptedAtMs = consent, sendScreenshots = pictures,
    )

    // --- the model's side ---

    @Test fun `no model means no picture`() {
        assertFalse(PictureRules.modelAllows(null))
    }

    @Test fun `a model with both switches off, or only one of them on, may not be sent a picture`() {
        assertFalse(PictureRules.modelAllows(model()))
        assertFalse(PictureRules.modelAllows(model(pictures = true, consent = null))) // pictures on, text consent never given
        assertFalse(PictureRules.modelAllows(model(pictures = false, consent = 1L))) // text consent given, pictures off
    }

    @Test fun `a model with the pictures switch on and the text consent given may be sent a picture`() {
        assertTrue(PictureRules.modelAllows(model(pictures = true, consent = 1L)))
    }

    // --- sizes ---

    @Test fun `a tall phone screen is shrunk to a long side of 1280 and keeps its shape`() {
        assertEquals(576 to 1280, PictureRules.target(1080, 2400))
        assertEquals(1280 to 576, PictureRules.target(2400, 1080))
    }

    @Test fun `a picture that is small enough is left as it is, never made bigger`() {
        assertEquals(800 to 600, PictureRules.target(800, 600))
        assertEquals(1280 to 1280, PictureRules.target(1280, 1280))
        assertEquals(1 to 1, PictureRules.target(1, 1))
    }

    @Test fun `a very thin picture keeps at least one pixel on its short side`() {
        assertEquals(1280 to 1, PictureRules.target(100_000, 10))
    }

    @Test fun `a picture with no size has no target`() {
        assertNull(PictureRules.target(0, 100))
        assertNull(PictureRules.target(100, 0))
        assertNull(PictureRules.target(-5, 100))
    }

    @Test fun `the decoder only skips pixels while the long side stays at 1280 or more`() {
        assertEquals(1, PictureRules.sampleSize(1080, 2400))
        assertEquals(1, PictureRules.sampleSize(500, 500))
        assertEquals(2, PictureRules.sampleSize(3000, 1500))
        assertEquals(4, PictureRules.sampleSize(6000, 3000))
        assertEquals(1, PictureRules.sampleSize(2559, 100)) // half would be 1279
        assertEquals(2, PictureRules.sampleSize(2560, 100)) // half is exactly 1280
    }

    @Test fun `text of a picture is allowed up to the limit and not beyond, and an empty one is never allowed`() {
        assertFalse(PictureRules.fits(0))
        assertFalse(PictureRules.fits(-1))
        assertTrue(PictureRules.fits(1))
        assertTrue(PictureRules.fits(PictureRules.MAX_BASE64_CHARS))
        assertFalse(PictureRules.fits(PictureRules.MAX_BASE64_CHARS + 1))
    }

    @Test fun `the send limit is under what the model client can carry and the qualities go from better to smaller`() {
        assertTrue(PictureRules.MAX_BASE64_CHARS < ChatImage.MAX_BASE64_CHARS)
        assertTrue(PictureRules.JPEG_QUALITIES.isNotEmpty())
        assertTrue(PictureRules.JPEG_QUALITIES.all { it in 1..100 })
        assertEquals(PictureRules.JPEG_QUALITIES.sortedDescending(), PictureRules.JPEG_QUALITIES)
    }

    // --- which files the reader may touch ---

    private fun capture(name: String): File = File(tmp.root, name).apply { writeText("x") }

    @Test fun `a capture file straight in the capture folder is accepted, from either tier`() {
        assertTrue(PictureRules.isCaptureFile(tmp.root, capture("shot-1700000000000.png").path))
        assertTrue(PictureRules.isCaptureFile(tmp.root, capture("shot-1700000000001-shell.png").path))
    }

    @Test fun `a file with any other name is refused`() {
        val names = listOf(
            "evil.png", "shot-.png", "shot-12a.png", "shot-12.jpg", "shot-12.png.bak", "xshot-12.png", "shot-12-shell-shell.png",
        )
        for (name in names) {
            assertFalse(name, PictureRules.isCaptureFile(tmp.root, capture(name).path))
        }
    }

    @Test fun `a file in another folder, or in a folder inside the capture folder, is refused`() {
        val other = tmp.newFolder("other")
        assertFalse(PictureRules.isCaptureFile(tmp.root, File(other, "shot-1.png").apply { writeText("x") }.path))
        val inner = File(tmp.root, "inner").apply { mkdirs() }
        assertFalse(PictureRules.isCaptureFile(tmp.root, File(inner, "shot-1.png").apply { writeText("x") }.path))
    }

    @Test fun `a path that climbs out of the folder with dots is refused, and one that stays inside is read as what it is`() {
        val folder = tmp.newFolder("shots")
        File(tmp.root, "shot-5.png").writeText("x") // next to the folder, not in it
        assertFalse(PictureRules.isCaptureFile(folder, folder.path + "/../shot-5.png"))
        File(folder, "shot-6.png").writeText("x")
        assertTrue(PictureRules.isCaptureFile(folder, folder.path + "/../shots/shot-6.png"))
    }

    @Test fun `a link that points out of the folder is refused even when it has a capture name`() {
        val outside = File(tmp.root, "secret.png").apply { writeText("x") }
        val folder = tmp.newFolder("shots")
        val link = File(folder, "shot-9.png")
        val made = try {
            Files.createSymbolicLink(link.toPath(), outside.toPath())
            true
        } catch (e: Exception) {
            false // a file system with no links: nothing to check here
        }
        assumeTrue(made)
        assertFalse(PictureRules.isCaptureFile(folder, link.path))
    }

    @Test fun `a file that is not there yet but has the right name and place is still a capture path`() {
        assertTrue(PictureRules.isCaptureFile(tmp.root, File(tmp.root, "shot-3.png").path))
    }

    @Test fun `an empty path and the folder itself are refused`() {
        assertFalse(PictureRules.isCaptureFile(tmp.root, ""))
        assertFalse(PictureRules.isCaptureFile(tmp.root, tmp.root.path))
    }
}

package app.autohost.schedule

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.autohost.core.data.secrets.AeadCipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UnlockPinStoreTest {

    /** Not real encryption: it only has to change the bytes and give them back. */
    private object Flip : AeadCipher {
        override val keyAlias = "test"

        override fun encrypt(plaintext: ByteArray) = flip(plaintext) to byteArrayOf(1)

        override fun decrypt(ciphertext: ByteArray, iv: ByteArray) = flip(ciphertext)

        private fun flip(bytes: ByteArray) = ByteArray(bytes.size) { (bytes[it].toInt() xor 0x55).toByte() }
    }

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val store = UnlockPinStore(context, Flip)

    @Before fun empty() = store.remove()

    @Test
    fun `a saved PIN comes back and is not written down as it is`() {
        assertTrue(store.save("246813"))

        assertEquals("246813", store.pin())
        assertEquals(UnlockPinStore.State.SAVED, store.state())
        val written = context.getSharedPreferences("unlock", Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse(written.contains("246813"))
    }

    @Test
    fun `only 4 to 16 digits are taken`() {
        for (bad in listOf("", "123", "12345678901234567", "12a4", "12 4")) assertFalse(bad, store.save(bad))
        assertEquals(UnlockPinStore.State.NONE, store.state())
    }

    @Test
    fun `a PIN marked as tried stays unused, even by a new store, until it is saved again`() {
        store.save("2468")
        store.trying()

        val later = UnlockPinStore(context, Flip)
        assertNull(later.pin())
        assertEquals(UnlockPinStore.State.REFUSED, later.state())

        later.save("1357")
        assertEquals("1357", later.pin())
    }

    @Test
    fun `removing it leaves nothing`() {
        store.save("2468")
        store.remove()

        assertNull(store.pin())
        assertEquals(UnlockPinStore.State.NONE, store.state())
    }
}

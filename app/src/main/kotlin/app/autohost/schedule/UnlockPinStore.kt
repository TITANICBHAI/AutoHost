package app.autohost.schedule

import android.content.Context
import app.autohost.core.data.secrets.AeadCipher
import app.autohost.core.engine.orchestrator.UnlockPin
import java.util.Base64

/**
 * S04-07: the phone's lock PIN or password, saved only when the person asks for timed runs to unlock the phone. Encrypted with its own
 * Keystore key, in its own file, outside the task secret store: no broker call reads it, and it is never shown, logged or
 * backed up. Tasks run as this app, so a hostile script could still get at it; the screen that saves it says so.
 */
class UnlockPinStore(context: Context, private val cipher: AeadCipher) : UnlockPin {

    enum class State {
        NONE,
        SAVED,

        /** It was tried and did not open the phone; it stays unused until saved again. */
        REFUSED,
    }

    private val prefs = context.getSharedPreferences("unlock", Context.MODE_PRIVATE)

    fun state(): State = when {
        prefs.getString(VALUE, null) == null -> State.NONE
        prefs.getBoolean(MARKED, false) -> State.REFUSED
        else -> State.SAVED
    }

    /** False when [secret] cannot be a lock PIN or password ([fits]), or this phone could not encrypt it. */
    fun save(secret: String): Boolean {
        if (!fits(secret)) return false
        val (sealed, iv) = runCatching { cipher.encrypt(secret.encodeToByteArray()) }.getOrNull() ?: return false
        val base64 = Base64.getEncoder()
        return prefs.edit()
            .putString(VALUE, base64.encodeToString(sealed))
            .putString(IV, base64.encodeToString(iv))
            .putBoolean(MARKED, false)
            .commit()
    }

    fun remove() {
        prefs.edit().clear().commit()
    }

    override fun pin(): String? {
        if (state() != State.SAVED) return null
        return runCatching {
            val base64 = Base64.getDecoder()
            val sealed = base64.decode(prefs.getString(VALUE, null))
            cipher.decrypt(sealed, base64.decode(prefs.getString(IV, null))).decodeToString()
        }.getOrNull()
    }

    // commit, not apply: the mark has to be on disk before the PIN is typed.
    override fun trying() {
        prefs.edit().putBoolean(MARKED, true).commit()
    }

    override fun settled() {
        prefs.edit().putBoolean(MARKED, false).commit()
    }

    companion object {
        const val MIN_LENGTH = 4
        const val MAX_LENGTH = 64

        /** The characters a lock password can hold: plain ASCII, spaces included. */
        fun allowed(c: Char): Boolean = c in ' '..'~'

        fun fits(secret: String): Boolean = secret.length in MIN_LENGTH..MAX_LENGTH && secret.all(::allowed)

        private const val VALUE = "value"
        private const val IV = "iv"
        private const val MARKED = "marked"
    }
}

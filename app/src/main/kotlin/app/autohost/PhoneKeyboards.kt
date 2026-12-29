package app.autohost

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import app.autohost.capabilities.a11y.KeyboardSwitch
import app.autohost.capabilities.ime.KeyboardLoan

/** S07-03: what the phone says about its keyboards, for the loan of AutoHost's own. */
class PhoneKeyboards(private val context: Context, private val switch: KeyboardSwitch) : KeyboardLoan.Keyboards {

    override fun ownId(): String? = context.getSystemService(InputMethodManager::class.java)
        ?.enabledInputMethodList
        ?.firstOrNull { it.packageName == context.packageName }
        ?.id

    override fun currentId(): String? = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)

    override fun canSwitch(): Boolean = switch.canSwitch()

    override fun switchTo(id: String): Boolean = switch.switchTo(id)
}

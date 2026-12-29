package app.autohost.capabilities.ime

import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/**
 * The AutoHost keyboard: the reliable text-entry surface for the `set_text` chain (plan §7.6). It has no keys;
 * its job is to be the *selected* IME so `InputConnection.commitText` works from the background, and to own
 * clipboard reads on API 29+ where only the focused app and the default IME may read the clipboard. INT-K2: it
 * draws one thin bar that says so and switches back to the person's own keyboard, so nobody is left with a
 * keyboard they cannot type on.
 */
class AutoHostKeyboardService : InputMethodService() {

    private var sessionToken: String? = null
    private var editorInfo: EditorInfo? = null

    override fun onCreate() {
        super.onCreate()
        // S07-03: a borrowed keyboard must answer for the clipboard even when no box is focused to start an input.
        ImeBridge.connect(this)
    }

    override fun onCreateInputView(): View {
        val density = resources.displayMetrics.density
        fun px(dp: Int): Int = (dp * density).toInt()
        val label = TextView(this).apply {
            text = getString(R.string.ime_bar_text)
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val back = Button(this).apply {
            text = getString(R.string.ime_bar_switch)
            isAllCaps = false
            setOnClickListener { switchBack() }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(48)
            setBackgroundColor(0xFF1E1B4B.toInt())
            setPadding(px(12), px(4), px(8), px(4))
            addView(label)
            addView(back)
        }
    }

    /** Back to the keyboard the person used before; with none to go back to, Android's switcher opens instead. */
    private fun switchBack() {
        val switched = try {
            switchToPreviousInputMethod()
        } catch (e: RuntimeException) {
            false
        }
        if (!switched) {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showInputMethodPicker()
        }
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        editorInfo = attribute
        sessionToken = attribute?.let { "${it.fieldId}:${it.inputType}:${System.identityHashCode(it)}" }
        ImeBridge.connect(this)
    }

    override fun onFinishInput() {
        sessionToken = null
        super.onFinishInput()
    }

    override fun onDestroy() {
        ImeBridge.disconnect(this)
        super.onDestroy()
    }

    /** Called by [ImeBridge] on the main thread. Never throws across the bridge. */
    fun handleCommit(text: String, clearFirst: Boolean, secret: Boolean): TextInputResult {
        val connection: InputConnection = currentInputConnection
            ?: return TextInputResult(TextInputResult.COMMIT_OUTCOME_UNKNOWN, detail = "no input connection")
        val session = sessionToken
            ?: return TextInputResult(TextInputResult.INPUT_SESSION_CHANGED, detail = "no focused editor")
        return try {
            InputConnectionTextEditor.commit(connection, text, clearFirst, session)
        } catch (e: RuntimeException) {
            TextInputResult(TextInputResult.COMMIT_OUTCOME_UNKNOWN, detail = "commit threw: ${e.message}")
        }
    }

    /** Clipboard read — allowed for the selected IME on API 29+; null when we are not focused. */
    fun clipboardText(): String? = try {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
    } catch (e: RuntimeException) {
        null
    }

    fun clipboardSet(text: String): Boolean = try {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("autohost", text))
        true
    } catch (e: RuntimeException) {
        false
    }

    /** Our input-method id as the system records it (`<pkg>/<cls>`), for ImeSelector. */
    fun inputMethodId(): String? = try {
        val info = getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        // The canonical id is "<package>/<class>"; build it directly — the service knows its own identity.
        "${packageName}/${javaClass.name}".takeIf { info != null }
    } catch (e: RuntimeException) {
        null
    }

    override fun onEvaluateFullscreenMode(): Boolean = false // never steal the screen; typing is host-driven

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean = super.onKeyDown(keyCode, event)
}

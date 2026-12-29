package app.autohost.ui2

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import app.autohost.AndroidHealthEnv
import app.autohost.AppGraph
import app.autohost.capabilities.ime.ImeSetup
import app.autohost.core.broker.security.InsecureFeatures

/** Reads the phone's real state into the pure [LiveAccess]. The only Android-touching part of the Phone tab's logic. */
object LiveAccessReader {

    fun read(context: Context, graph: AppGraph): LiveAccess {
        val env = AndroidHealthEnv.build(
            context,
            graph.a11yConnected(),
            workerAlive = true,
            devApiEnabled = graph.devApiEnabled,
        )
        val defaultIme = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
        // INT-K2: the keyboard is taken in two steps (switch it on, then choose it), so both are read.
        val enabledKeyboards = context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList.orEmpty().map { it.packageName }
        val keyboard = ImeSetup.state(enabledKeyboards, defaultIme, context.packageName)
        val switchState = graph.insecureSwitches.state
        // INT-L1: "ask your AI model" has no Security switch (the check below would call it allowed whatever the person chose),
        // so it counts as on only when the model the person let scripts use is ready.
        val switchesOn = FeatureCatalog.all
            .filter { it.need == Need.SWITCH && it.capabilityId != FeatureCatalog.AI_LLM }
            .filter { InsecureFeatures.evaluate(it.capabilityId, null, switchState) == InsecureFeatures.Decision.Allowed }
            .map { it.capabilityId }
            .toSet()
            .let { if (graph.aiFacts.scriptsModelReady) it + FeatureCatalog.AI_LLM else it }
        return LiveAccess(
            accessibilityOn = env.accessibilityConnected,
            notificationAccessOn = env.notificationListenerConnected,
            keyboardSelected = keyboard == ImeSetup.State.CHOSEN,
            keyboardEnabled = ImeSetup.isOn(keyboard),
            keyboardBorrowable = android.os.Build.VERSION.SDK_INT >= 30,
            advancedLive = graph.shellTransportStatuses().any { it.second == "live" },
            secureSettingsGranted = env.writeSecureSettings,
            unsafeSwitchesOn = switchesOn,
            batteryExempt = env.batteryExemption,
        )
    }
}

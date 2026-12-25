package app.autohost.capabilities.ime

/**
 * INT-K2: where the AutoHost keyboard stands on this phone, in the two steps Android makes the person take.
 *
 * Android's keyboard switcher lists only keyboards that are already switched on. A keyboard that was never switched on in
 * the system's keyboard list cannot be chosen there. That is what the owner hit on 2026-12-16: the app asked him to choose
 * its keyboard and it was not in the switcher. Keeping the two steps apart lets the app send the person to the right
 * screen and say which step they are on.
 */
object ImeSetup {

    enum class State {
        /** Not switched on yet: the person has to switch it on in the keyboard list first. */
        NOT_ON,

        /** Switched on, but another keyboard is in use: the switcher can offer it. */
        ON,

        /** The keyboard in use. */
        CHOSEN,
    }

    /**
     * [enabledPackages] are the packages of the keyboards that are switched on (what the switcher lists). [chosenId] is the
     * keyboard in use as the system writes it, `package/class`, or null when unknown. [packageName] is this app.
     */
    fun state(enabledPackages: Collection<String>, chosenId: String?, packageName: String): State = when {
        chosenId != null && chosenId.startsWith("$packageName/") -> State.CHOSEN
        packageName in enabledPackages -> State.ON
        else -> State.NOT_ON
    }

    /** True once the keyboard is switched on, whether or not it is the one in use. */
    fun isOn(state: State): Boolean = state != State.NOT_ON
}

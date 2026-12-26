package app.autohost.ui2.macro

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The floating markers on top of another app. Implemented by the overlay; a fake stands in for it in tests. */
interface MarkerSurface {
    /**
     * Shows the bar with "Add marker", "Done" and "Cancel". At most [max] markers can be placed; [onDone] gets their centres
     * in screen pixels, in the order they are numbered. Returns false when nothing could be shown.
     */
    fun show(max: Int, onDone: (List<Pair<Int, Int>>) -> Unit, onCancel: () -> Unit): Boolean

    fun hide()
}

/**
 * "Place markers on the screen": opens the app, lets the person drag markers onto the spots to tap, and hands the spots back
 * to the editor through [placed]. Everything the phone provides comes in as a function, so the rules run without a phone.
 */
class SpotMarkers(
    private val ready: () -> Boolean,
    private val openApp: (String) -> Boolean,
    private val screen: () -> Pair<Int, Int>,
    private val surface: MarkerSurface,
    private val comeBack: () -> Unit,
) {
    private val result = MutableStateFlow<List<Spot>?>(null)

    /** The spots of the last finished placing, until [consume]. */
    val placed: StateFlow<List<Spot>?> = result.asStateFlow()

    fun start(pkg: String, max: Int): PeekStart {
        if (pkg.isBlank()) return PeekStart.NO_APP
        if (!ready()) return PeekStart.NEEDS_ACCESSIBILITY
        cancel()
        val opened = openApp(pkg)
        val shown = surface.show(
            max = max,
            onDone = { centres ->
                surface.hide()
                val (width, height) = screen()
                if (centres.isNotEmpty()) result.value = centres.map { Spot.ofPixels(it.first, it.second, width, height) }
                comeBack()
            },
            onCancel = {
                surface.hide()
                comeBack()
            },
        )
        // the bar can only be refused when the service went away between the check and the call
        if (!shown) return PeekStart.NEEDS_ACCESSIBILITY
        return if (opened) PeekStart.OPENED else PeekStart.OPEN_IT_YOURSELF
    }

    fun consume() {
        result.value = null
    }

    /** Takes the markers off the screen and forgets any result not yet taken. */
    fun cancel() {
        surface.hide()
        result.value = null
    }
}

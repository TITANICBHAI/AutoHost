package app.autohost.schedule

import app.autohost.core.broker.CallContext
import app.autohost.core.broker.CapabilityProvider
import app.autohost.core.broker.DeviceEnv
import app.autohost.core.engine.orchestrator.ScreenReady
import app.autohost.core.model.Availability
import app.autohost.core.model.Envelope
import app.autohost.core.model.ErrorCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * S06-01: the `device.unlock` capability, so that a macro step can ask for what timed runs already do ([ScreenReady]). The
 * PIN or password never crosses this call in either direction: a run can only ask for the phone to be opened, and only with the
 * `device.unlock` grant. The screen is held until that run has ended, then locked again unless it asked otherwise.
 */
class UnlockProvider(
    private val screen: ScreenReady,
    private val serviceOn: () -> Boolean,
    private val mayAsk: (runId: String) -> Boolean,
    private val scope: CoroutineScope,
    private val awaitRunEnd: suspend (runId: String) -> Unit,
) : CapabilityProvider {

    override val capabilityId: String = "device.unlock"
    override val providerId: String = "unlock.a11y"
    override val tier: String = "T1"

    override fun availability(env: DeviceEnv): Availability = Availability.Available

    override fun permissionFor(method: String, args: JsonObject): String? = if (method == "open") PERMISSION else null

    override suspend fun invoke(ctx: CallContext, method: String, args: JsonObject): Envelope {
        if (method != "open") return Envelope.err(ErrorCode.INVALID_ARGS, "unknown device.unlock method '$method'")
        if (!mayAsk(ctx.runId)) {
            return Envelope.err(
                ErrorCode.PERMISSION_DENIED,
                "Only a run you start by hand, or one set for a time, may unlock the phone.",
                reason = "UNLOCK_START_REFUSED",
            )
        }
        if (!serviceOn()) {
            return Envelope.err(
                ErrorCode.CAPABILITY_UNAVAILABLE,
                "Unlocking needs AutoHost switched on under Accessibility.",
                reason = "A11Y_SERVICE_OFF",
                fixAction = "OPEN_ACCESSIBILITY_SETTINGS",
            )
        }
        val lockAgain = (args["lock_again"] as? JsonPrimitive)?.booleanOrNull ?: true
        return when (val result = screen.open()) {
            ScreenReady.Result.Ready -> {
                scope.launch {
                    awaitRunEnd(ctx.runId)
                    if (!lockAgain) screen.keepUnlocked()
                    screen.close()
                }
                Envelope.ok(buildJsonObject { put("unlocked", true) })
            }
            is ScreenReady.Result.Blocked ->
                Envelope.err(ErrorCode.NEEDS_SETUP, words(result.reason), reason = result.reason)
        }
    }

    private fun words(reason: String): String = when (reason) {
        "SECURE_LOCK" ->
            "The phone has a lock that was not opened. Save its PIN or password in AutoHost; a pattern cannot be used."
        "UNLOCK_PIN_REFUSED" ->
            "The saved PIN or password did not open the phone, so it won't be tried again. Save it again in AutoHost."
        else -> "The screen could not be turned on and unlocked."
    }

    companion object {
        const val PERMISSION = "device.unlock"
    }
}

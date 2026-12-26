package app.autohost.ui

import app.autohost.core.engine.health.HealthCheck
import app.autohost.core.engine.health.HealthRegistry

/**
 * What the health screen shows where. A few checks only matter to people who write tasks from a computer or use shell
 * access; no task needs them, so they are kept apart from real problems and folded away.
 */
object HealthView {

    val ADVANCED_IDS = setOf("write_secure_settings", "shell_tier", "dev_api")

    /** The results without the advanced checks that are not set up. */
    fun main(all: HealthRegistry.Grouped): HealthRegistry.Grouped = all.copy(
        needsFix = all.needsFix.filterNot(::isAdvanced),
        autofixable = all.autofixable.filterNot(::isAdvanced),
        optional = all.optional.filterNot(::isAdvanced),
    )

    /** The advanced checks that are not set up. */
    fun advanced(all: HealthRegistry.Grouped): List<HealthCheck.Outcome> =
        (all.needsFix + all.autofixable + all.optional).filter(::isAdvanced)

    private fun isAdvanced(outcome: HealthCheck.Outcome): Boolean = outcome.check.id in ADVANCED_IDS
}

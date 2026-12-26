package app.autohost.ui2.macro

import app.autohost.core.engine.events.EventSourceCatalog
import app.autohost.core.engine.tasks.GrantService
import kotlinx.serialization.json.JsonObject

/**
 * The grants a macro's own "When" needs. The trigger runtime drops an event when the target task does not hold the source's
 * permission, and a quick macro has no review screen: the person picked the event and pressed Save, so saving records it.
 */
object MacroTriggerGrants {

    fun records(sources: List<String>, fingerprint: (JsonObject) -> String): List<GrantService.GrantRecord> {
        val scope = JsonObject(emptyMap())
        return sources.mapNotNull { EventSourceCatalog.byKind(it)?.requiredGrant }
            .distinct()
            .map { permission -> GrantService.GrantRecord(permission, permission, scope, fingerprint(scope), required = true) }
    }
}

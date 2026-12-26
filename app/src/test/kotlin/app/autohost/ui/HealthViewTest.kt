package app.autohost.ui

import app.autohost.core.engine.health.CheckResult
import app.autohost.core.engine.health.HealthCheck
import app.autohost.core.engine.health.HealthEnv
import app.autohost.core.engine.health.HealthRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class HealthViewTest {

    private fun issue(checkId: String): HealthCheck.Outcome {
        val check = object : HealthCheck(id = checkId, title = checkId, required = false) {
            override fun appliesTo(env: HealthEnv) = true
            override fun diagnose(env: HealthEnv): CheckResult = CheckResult.Issue("X", "x")
        }
        return HealthCheck.Outcome(check, CheckResult.Issue("X", "x"))
    }

    private val all = HealthRegistry.Grouped(
        needsFix = listOf(issue("accessibility")),
        autofixable = emptyList(),
        optional = listOf(issue("battery"), issue("write_secure_settings"), issue("shell_tier"), issue("dev_api")),
        healthy = emptyList(),
    )

    @Test
    fun `given computer only checks when shown then they are kept out of the main lists`() {
        val main = HealthView.main(all)
        assertEquals(listOf("accessibility"), main.needsFix.map { it.check.id })
        assertEquals(listOf("battery"), main.optional.map { it.check.id })
        assertEquals(listOf("write_secure_settings", "shell_tier", "dev_api"), HealthView.advanced(all).map { it.check.id })
    }
}

package app.autohost.service

import app.autohost.R

/** S07-04: what the always-on status notification says. Pure, so the choice is tested without a phone. */
data class StatusCard(val title: Int, val text: Int, val stop: Boolean) {
    companion object {
        fun of(running: Boolean, canTouch: Boolean): StatusCard = when {
            running -> StatusCard(R.string.run_notification_title, R.string.status_running_text, stop = true)
            canTouch -> StatusCard(R.string.status_ready_title, R.string.status_ready_text, stop = false)
            else -> StatusCard(R.string.status_no_access_title, R.string.status_no_access_text, stop = false)
        }
    }
}

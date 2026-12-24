package app.autohost.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Temporary, removed by the next commit: proves that the new Android-version check reads the plain Kotlin modules too. */
internal fun apiCanary(): LocalDate = LocalDate.ofInstant(Instant.EPOCH, ZoneOffset.UTC)

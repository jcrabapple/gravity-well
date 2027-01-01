package us.snakepit.gravitywell.util

import java.time.Instant
import java.time.OffsetDateTime

object IsoTimestamps {

    fun parseIsoInstantOrNull(iso: String?): Instant? {
        val raw = iso?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return runCatching { Instant.parse(raw) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrNull()
    }

    fun parseIsoMillisOrNull(iso: String?): Long? =
        parseIsoInstantOrNull(iso)?.toEpochMilli()
}

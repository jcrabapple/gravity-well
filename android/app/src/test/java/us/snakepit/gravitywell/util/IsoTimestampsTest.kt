package us.snakepit.gravitywell.util

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IsoTimestampsTest {

    @Test
    fun `parses valid UTC ISO-8601 timestamps with optional whitespace`() {
        val expected = Instant.parse("2026-11-24T23:00:00Z")
        assertEquals(expected, IsoTimestamps.parseIsoInstantOrNull("2026-11-24T23:00:00Z"))
        assertEquals(expected, IsoTimestamps.parseIsoInstantOrNull("  2026-11-24T23:00:00Z \n"))
        assertEquals(expected.toEpochMilli(), IsoTimestamps.parseIsoMillisOrNull("2026-11-24T23:00:00Z"))
    }

    @Test
    fun `falls back to OffsetDateTime for non-Z offset timestamps`() {
        val expected = Instant.parse("2026-11-24T23:00:00Z")
        assertEquals(expected, IsoTimestamps.parseIsoInstantOrNull("2026-11-24T18:00:00-05:00"))
        assertEquals(expected.toEpochMilli(), IsoTimestamps.parseIsoMillisOrNull("2026-11-25T01:00:00+02:00"))
    }

    @Test
    fun `returns null for null blank or malformed timestamps`() {
        assertNull(IsoTimestamps.parseIsoInstantOrNull(null))
        assertNull(IsoTimestamps.parseIsoInstantOrNull(""))
        assertNull(IsoTimestamps.parseIsoInstantOrNull("   "))
        assertNull(IsoTimestamps.parseIsoInstantOrNull("not-a-timestamp"))
        assertNull(IsoTimestamps.parseIsoMillisOrNull(null))
        assertNull(IsoTimestamps.parseIsoMillisOrNull(""))
        assertNull(IsoTimestamps.parseIsoMillisOrNull("2026-11-24"))
    }
}

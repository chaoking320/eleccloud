package com.retry.platform.client.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DurationParserTest {

    @Test
    void parseDurationMsSupportsPlainMinutesAndTimeUnits() {
        assertEquals(180_000L, DurationParser.parseDurationMs("3", -1L));
        assertEquals(500L, DurationParser.parseDurationMs("500ms", -1L));
        assertEquals(5_000L, DurationParser.parseDurationMs("5s", -1L));
        assertEquals(120_000L, DurationParser.parseDurationMs("2m", -1L));
        assertEquals(3_600_000L, DurationParser.parseDurationMs("1h", -1L));
        assertEquals(60_000L, DurationParser.parseDurationMs("invalid", 60_000L));
        assertEquals(60_000L, DurationParser.parseDurationMs("-5", 60_000L));
    }

    @Test
    void applyJitterRespectsBoundsAndFloor() {
        assertEquals(10_000L, DurationParser.applyJitter(10_000L, null, 200L));
        assertEquals(10_000L, DurationParser.applyJitter(10_000L, 0.0d, 200L));
        assertEquals(200L, DurationParser.applyJitter(50L, 0.0d, 200L));

        for (int i = 0; i < 50; i++) {
            long jittered = DurationParser.applyJitter(10_000L, 0.2d, 200L);
            assertTrue(jittered >= 8_000L && jittered <= 12_000L,
                    "Expected jittered delay in [8000, 12000], got: " + jittered);
        }
    }
}

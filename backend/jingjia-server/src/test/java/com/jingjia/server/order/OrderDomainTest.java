package com.jingjia.server.order;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderDomainTest {

    private final Instant serviceStart = Instant.parse("2026-12-20T02:00:00Z");
    private final RulesSnapshot rules = RulesSnapshot.forCommute(30);

    @Test
    void defaultRulesMatchSpec() {
        assertEquals(new RulesSnapshot(30, 15, 15, 10, 15), RulesSnapshot.DEFAULT);
        assertEquals(new RulesSnapshot(45, 15, 15, 10, 15), RulesSnapshot.forCommute(45));
    }

    @Test
    void occupiedStartAndCommittedEndFollowFormula() {
        assertEquals(45, OrderTimes.leadMinutes(rules));
        assertEquals(Instant.parse("2026-12-20T01:15:00Z"),
                OrderTimes.occupiedStart(serviceStart, rules));
        assertEquals(Instant.parse("2026-12-20T04:45:00Z"),
                OrderTimes.committedEnd(serviceStart, 150, rules));
    }

    @Test
    void targetEndUsesActualStartWhenPresentAndNeverBeforeCommittedEnd() {
        Instant committedEnd = Instant.parse("2026-12-20T05:00:00Z");
        Instant actualStart = Instant.parse("2026-12-20T03:00:00Z");

        assertEquals(committedEnd,
                OrderTimes.targetEnd(committedEnd, serviceStart, null, 100, rules));
        assertEquals(Instant.parse("2026-12-20T05:25:00Z"),
                OrderTimes.targetEnd(committedEnd, serviceStart, null, 190, rules));
        assertEquals(Instant.parse("2026-12-20T06:25:00Z"),
                OrderTimes.targetEnd(committedEnd, serviceStart, actualStart, 190, rules));
    }

    @Test
    void effectiveEndTakesMaxOfCommittedApprovedAndPending() {
        Instant committedEnd = Instant.parse("2026-12-20T05:00:00Z");
        Instant approved = Instant.parse("2026-12-20T05:30:00Z");
        Instant pending = Instant.parse("2026-12-20T06:00:00Z");

        assertEquals(committedEnd, OrderTimes.effectiveEnd(committedEnd, null, null));
        assertEquals(approved, OrderTimes.effectiveEnd(committedEnd, approved, null));
        assertEquals(pending, OrderTimes.effectiveEnd(committedEnd, approved, pending));
    }

    @Test
    void windowCoverageRequiresSingleWindowAroundWholeOccupancy() {
        Instant windowStart = Instant.parse("2026-12-20T01:00:00Z");
        Instant windowEnd = Instant.parse("2026-12-20T10:00:00Z");
        Instant occupied = Instant.parse("2026-12-20T01:15:00Z");
        Instant effective = Instant.parse("2026-12-20T05:00:00Z");

        assertTrue(OrderTimes.windowCovers(windowStart, windowEnd, occupied, effective));
        assertTrue(OrderTimes.windowCovers(occupied, effective, occupied, effective));
        assertFalse(OrderTimes.windowCovers(windowStart, effective.minusMillis(1), occupied, effective));
        assertFalse(OrderTimes.windowCovers(occupied.plusMillis(1), windowEnd, occupied, effective));
    }

    @Test
    void slotOverlapUsesHalfOpenIntervals() {
        Instant existingStart = Instant.parse("2026-12-20T01:15:00Z");
        Instant existingEnd = Instant.parse("2026-12-20T05:00:00Z");

        assertTrue(OrderTimes.slotsOverlap(existingStart, existingEnd,
                Instant.parse("2026-12-20T04:59:59Z"), Instant.parse("2026-12-20T07:00:00Z")));
        assertFalse(OrderTimes.slotsOverlap(existingStart, existingEnd,
                existingEnd, Instant.parse("2026-12-20T08:00:00Z")));
        assertFalse(OrderTimes.slotsOverlap(existingStart, existingEnd,
                Instant.parse("2026-12-19T23:00:00Z"), existingStart));
    }

    @Test
    void orderNoUsesShanghaiServiceDateAndPaddedId() {
        assertEquals("JJ20261220010", OrderNo.generate(serviceStart, 10));
        assertEquals("JJ20261220001", OrderNo.generate(serviceStart, 1));
        assertEquals("JJ202612211000", OrderNo.generate(Instant.parse("2026-12-20T16:30:00Z"), 1000));
        assertEquals("JJ202612201234", OrderNo.generate(serviceStart, 1234));
    }
}

package com.jingjia.server.order;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** 订单时间公式与占用判定（规格 §4.4）。所有计算以 UTC 瞬时为准。 */
public final class OrderTimes {

    private static final ZoneId SERVICE_ZONE = ZoneId.of("Asia/Shanghai");

    private OrderTimes() {
    }

    public static int leadMinutes(RulesSnapshot rules) {
        return rules.commuteMinutes() + rules.bufferBeforeMinutes();
    }

    public static Instant occupiedStart(Instant serviceStart, RulesSnapshot rules) {
        return serviceStart.minus(Duration.ofMinutes(leadMinutes(rules)));
    }

    public static Instant committedEnd(Instant serviceStart, int totalMinutes, RulesSnapshot rules) {
        return serviceStart.plus(Duration.ofMinutes((long) totalMinutes + rules.bufferAfterMinutes()));
    }

    public static Instant targetEnd(Instant committedEnd, Instant serviceStart, Instant actualStart,
                                    int quoteTotalMinutes, RulesSnapshot rules) {
        Instant base = actualStart != null ? actualStart : serviceStart;
        Instant quoted = base.plus(Duration.ofMinutes((long) quoteTotalMinutes + rules.bufferAfterMinutes()));
        return committedEnd.isAfter(quoted) ? committedEnd : quoted;
    }

    public static Instant effectiveEnd(Instant committedEnd, Instant approvedTargetEnd, Instant pendingTargetEnd) {
        Instant result = committedEnd;
        if (approvedTargetEnd != null && approvedTargetEnd.isAfter(result)) {
            result = approvedTargetEnd;
        }
        if (pendingTargetEnd != null && pendingTargetEnd.isAfter(result)) {
            result = pendingTargetEnd;
        }
        return result;
    }

    /** 存在同一个工作窗口覆盖整段占用：{@code windowStart <= occupiedStart && effectiveEnd <= windowEnd}。 */
    public static boolean windowCovers(Instant windowStart, Instant windowEnd,
                                       Instant occupiedStart, Instant effectiveEnd) {
        return !windowStart.isAfter(occupiedStart) && !effectiveEnd.isAfter(windowEnd);
    }

    /** 时段冲突：{@code existing.occupied_start < new.effective_end && existing.effective_end > new.occupied_start}。 */
    public static boolean slotsOverlap(Instant existingOccupiedStart, Instant existingEffectiveEnd,
                                       Instant newOccupiedStart, Instant newEffectiveEnd) {
        return existingOccupiedStart.isBefore(newEffectiveEnd)
                && existingEffectiveEnd.isAfter(newOccupiedStart);
    }

    public static LocalDateTime toUtc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    public static Instant fromUtc(LocalDateTime utc) {
        return utc.toInstant(ZoneOffset.UTC);
    }

    public static ZoneId serviceZone() {
        return SERVICE_ZONE;
    }

    public static LocalDate serviceDate(Instant instant) {
        return instant.atZone(SERVICE_ZONE).toLocalDate();
    }
}

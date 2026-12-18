package com.jingjia.server.availability;

import java.time.LocalDateTime;

public class OccupiedRow {

    private LocalDateTime occupiedStart;
    private LocalDateTime effectiveEnd;

    public LocalDateTime getOccupiedStart() {
        return occupiedStart;
    }

    public void setOccupiedStart(LocalDateTime occupiedStart) {
        this.occupiedStart = occupiedStart;
    }

    public LocalDateTime getEffectiveEnd() {
        return effectiveEnd;
    }

    public void setEffectiveEnd(LocalDateTime effectiveEnd) {
        this.effectiveEnd = effectiveEnd;
    }
}

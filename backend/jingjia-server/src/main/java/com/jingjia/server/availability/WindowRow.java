package com.jingjia.server.availability;

import java.time.LocalDateTime;

public class WindowRow {

    private LocalDateTime windowStart;
    private LocalDateTime windowEnd;

    public LocalDateTime getWindowStart() {
        return windowStart;
    }

    public void setWindowStart(LocalDateTime windowStart) {
        this.windowStart = windowStart;
    }

    public LocalDateTime getWindowEnd() {
        return windowEnd;
    }

    public void setWindowEnd(LocalDateTime windowEnd) {
        this.windowEnd = windowEnd;
    }
}

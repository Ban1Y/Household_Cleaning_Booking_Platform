package com.jingjia.server.order.exception;

import java.time.LocalDateTime;

/** t_order_exception 行的 Java 投影。 */
public class OrderExceptionRow {

    private Long id;
    private String type;
    private long orderId;
    private String requestId;
    private LocalDateTime requestedTargetEnd;
    private LocalDateTime committedEnd;
    private LocalDateTime actualFinish;
    private Integer overPlanMinutes;
    private LocalDateTime recordedAt;
    private boolean resolved;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public long getOrderId() {
        return orderId;
    }

    public void setOrderId(long orderId) {
        this.orderId = orderId;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public LocalDateTime getRequestedTargetEnd() {
        return requestedTargetEnd;
    }

    public void setRequestedTargetEnd(LocalDateTime requestedTargetEnd) {
        this.requestedTargetEnd = requestedTargetEnd;
    }

    public LocalDateTime getCommittedEnd() {
        return committedEnd;
    }

    public void setCommittedEnd(LocalDateTime committedEnd) {
        this.committedEnd = committedEnd;
    }

    public LocalDateTime getActualFinish() {
        return actualFinish;
    }

    public void setActualFinish(LocalDateTime actualFinish) {
        this.actualFinish = actualFinish;
    }

    public Integer getOverPlanMinutes() {
        return overPlanMinutes;
    }

    public void setOverPlanMinutes(Integer overPlanMinutes) {
        this.overPlanMinutes = overPlanMinutes;
    }

    public LocalDateTime getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(LocalDateTime recordedAt) {
        this.recordedAt = recordedAt;
    }

    public boolean isResolved() {
        return resolved;
    }

    public void setResolved(boolean resolved) {
        this.resolved = resolved;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}

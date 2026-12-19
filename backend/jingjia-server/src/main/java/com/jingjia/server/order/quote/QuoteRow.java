package com.jingjia.server.order.quote;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** t_order_quote 行的 Java 投影。 */
public class QuoteRow {

    private Long id;
    private long orderId;
    private int version;
    private String purpose;
    private Long baseApprovedQuoteId;
    private String status;
    private String currency;
    private BigDecimal totalAmount;
    private int totalMinutes;
    private int addedMinutes;
    private LocalDateTime targetEnd;
    private LocalDateTime expiresAt;
    private long submittedBy;
    private LocalDateTime submittedAt;
    private Long confirmedBy;
    private LocalDateTime confirmedAt;
    private String terminalReason;
    private String contentHash;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public long getOrderId() {
        return orderId;
    }

    public void setOrderId(long orderId) {
        this.orderId = orderId;
    }

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }

    public String getPurpose() {
        return purpose;
    }

    public void setPurpose(String purpose) {
        this.purpose = purpose;
    }

    public Long getBaseApprovedQuoteId() {
        return baseApprovedQuoteId;
    }

    public void setBaseApprovedQuoteId(Long baseApprovedQuoteId) {
        this.baseApprovedQuoteId = baseApprovedQuoteId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public void setTotalAmount(BigDecimal totalAmount) {
        this.totalAmount = totalAmount;
    }

    public int getTotalMinutes() {
        return totalMinutes;
    }

    public void setTotalMinutes(int totalMinutes) {
        this.totalMinutes = totalMinutes;
    }

    public int getAddedMinutes() {
        return addedMinutes;
    }

    public void setAddedMinutes(int addedMinutes) {
        this.addedMinutes = addedMinutes;
    }

    public LocalDateTime getTargetEnd() {
        return targetEnd;
    }

    public void setTargetEnd(LocalDateTime targetEnd) {
        this.targetEnd = targetEnd;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public long getSubmittedBy() {
        return submittedBy;
    }

    public void setSubmittedBy(long submittedBy) {
        this.submittedBy = submittedBy;
    }

    public LocalDateTime getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(LocalDateTime submittedAt) {
        this.submittedAt = submittedAt;
    }

    public Long getConfirmedBy() {
        return confirmedBy;
    }

    public void setConfirmedBy(Long confirmedBy) {
        this.confirmedBy = confirmedBy;
    }

    public LocalDateTime getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(LocalDateTime confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public String getTerminalReason() {
        return terminalReason;
    }

    public void setTerminalReason(String terminalReason) {
        this.terminalReason = terminalReason;
    }

    public String getContentHash() {
        return contentHash;
    }

    public void setContentHash(String contentHash) {
        this.contentHash = contentHash;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}

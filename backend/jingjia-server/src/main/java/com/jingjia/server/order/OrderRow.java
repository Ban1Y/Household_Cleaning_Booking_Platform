package com.jingjia.server.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** t_service_order 行的 Java 投影（不直接向 HTTP 暴露原始列）。 */
public class OrderRow {

    private Long id;
    private String orderNo;
    private long employerId;
    private long houseId;
    private long cleanerId;
    private String state;
    private int rowVersion;
    private LocalDateTime serviceStart;
    private LocalDateTime occupiedStart;
    private LocalDateTime committedEnd;
    private LocalDateTime effectiveEnd;
    private boolean reservationActive;
    private Long pendingQuoteId;
    private Long approvedQuoteId;
    private int quoteSeq;
    private LocalDateTime acceptDeadline;
    private String bookingItemsJson;
    private String rulesSnapshotJson;
    private String rawInput;
    private String addressSnapshot;
    private String houseLabelSnapshot;
    private String layoutSnapshot;
    private BigDecimal areaSqmSnapshot;
    private Long aiParseId;
    private LocalDateTime actualStart;
    private LocalDateTime actualFinish;
    private String serviceResult;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getOrderNo() {
        return orderNo;
    }

    public void setOrderNo(String orderNo) {
        this.orderNo = orderNo;
    }

    public long getEmployerId() {
        return employerId;
    }

    public void setEmployerId(long employerId) {
        this.employerId = employerId;
    }

    public long getHouseId() {
        return houseId;
    }

    public void setHouseId(long houseId) {
        this.houseId = houseId;
    }

    public long getCleanerId() {
        return cleanerId;
    }

    public void setCleanerId(long cleanerId) {
        this.cleanerId = cleanerId;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public int getRowVersion() {
        return rowVersion;
    }

    public void setRowVersion(int rowVersion) {
        this.rowVersion = rowVersion;
    }

    public LocalDateTime getServiceStart() {
        return serviceStart;
    }

    public void setServiceStart(LocalDateTime serviceStart) {
        this.serviceStart = serviceStart;
    }

    public LocalDateTime getOccupiedStart() {
        return occupiedStart;
    }

    public void setOccupiedStart(LocalDateTime occupiedStart) {
        this.occupiedStart = occupiedStart;
    }

    public LocalDateTime getCommittedEnd() {
        return committedEnd;
    }

    public void setCommittedEnd(LocalDateTime committedEnd) {
        this.committedEnd = committedEnd;
    }

    public LocalDateTime getEffectiveEnd() {
        return effectiveEnd;
    }

    public void setEffectiveEnd(LocalDateTime effectiveEnd) {
        this.effectiveEnd = effectiveEnd;
    }

    public boolean isReservationActive() {
        return reservationActive;
    }

    public void setReservationActive(boolean reservationActive) {
        this.reservationActive = reservationActive;
    }

    public Long getPendingQuoteId() {
        return pendingQuoteId;
    }

    public void setPendingQuoteId(Long pendingQuoteId) {
        this.pendingQuoteId = pendingQuoteId;
    }

    public Long getApprovedQuoteId() {
        return approvedQuoteId;
    }

    public void setApprovedQuoteId(Long approvedQuoteId) {
        this.approvedQuoteId = approvedQuoteId;
    }

    public int getQuoteSeq() {
        return quoteSeq;
    }

    public void setQuoteSeq(int quoteSeq) {
        this.quoteSeq = quoteSeq;
    }

    public LocalDateTime getAcceptDeadline() {
        return acceptDeadline;
    }

    public void setAcceptDeadline(LocalDateTime acceptDeadline) {
        this.acceptDeadline = acceptDeadline;
    }

    public String getBookingItemsJson() {
        return bookingItemsJson;
    }

    public void setBookingItemsJson(String bookingItemsJson) {
        this.bookingItemsJson = bookingItemsJson;
    }

    public String getRulesSnapshotJson() {
        return rulesSnapshotJson;
    }

    public void setRulesSnapshotJson(String rulesSnapshotJson) {
        this.rulesSnapshotJson = rulesSnapshotJson;
    }

    public String getRawInput() {
        return rawInput;
    }

    public void setRawInput(String rawInput) {
        this.rawInput = rawInput;
    }

    public String getAddressSnapshot() {
        return addressSnapshot;
    }

    public void setAddressSnapshot(String addressSnapshot) {
        this.addressSnapshot = addressSnapshot;
    }

    public String getHouseLabelSnapshot() {
        return houseLabelSnapshot;
    }

    public void setHouseLabelSnapshot(String houseLabelSnapshot) {
        this.houseLabelSnapshot = houseLabelSnapshot;
    }

    public String getLayoutSnapshot() {
        return layoutSnapshot;
    }

    public void setLayoutSnapshot(String layoutSnapshot) {
        this.layoutSnapshot = layoutSnapshot;
    }

    public BigDecimal getAreaSqmSnapshot() {
        return areaSqmSnapshot;
    }

    public void setAreaSqmSnapshot(BigDecimal areaSqmSnapshot) {
        this.areaSqmSnapshot = areaSqmSnapshot;
    }

    public Long getAiParseId() {
        return aiParseId;
    }

    public void setAiParseId(Long aiParseId) {
        this.aiParseId = aiParseId;
    }

    public LocalDateTime getActualStart() {
        return actualStart;
    }

    public void setActualStart(LocalDateTime actualStart) {
        this.actualStart = actualStart;
    }

    public LocalDateTime getActualFinish() {
        return actualFinish;
    }

    public void setActualFinish(LocalDateTime actualFinish) {
        this.actualFinish = actualFinish;
    }

    public String getServiceResult() {
        return serviceResult;
    }

    public void setServiceResult(String serviceResult) {
        this.serviceResult = serviceResult;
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

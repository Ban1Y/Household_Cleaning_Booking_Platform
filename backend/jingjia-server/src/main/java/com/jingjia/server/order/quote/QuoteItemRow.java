package com.jingjia.server.order.quote;

import java.math.BigDecimal;

/** t_order_quote_item 行的投影。 */
public class QuoteItemRow {

    private String lineKey;
    private long sourceItemId;
    private String nameSnapshot;
    private String pricingMode;
    private BigDecimal areaSqm;
    private BigDecimal unitPrice;
    private String currency;
    private int quantity;
    private int durationMinutes;
    private int lineMinutes;
    private boolean isExtra;

    public String getLineKey() {
        return lineKey;
    }

    public void setLineKey(String lineKey) {
        this.lineKey = lineKey;
    }

    public long getSourceItemId() {
        return sourceItemId;
    }

    public void setSourceItemId(long sourceItemId) {
        this.sourceItemId = sourceItemId;
    }

    public String getNameSnapshot() {
        return nameSnapshot;
    }

    public void setNameSnapshot(String nameSnapshot) {
        this.nameSnapshot = nameSnapshot;
    }

    public String getPricingMode() {
        return pricingMode;
    }

    public void setPricingMode(String pricingMode) {
        this.pricingMode = pricingMode;
    }

    public BigDecimal getAreaSqm() {
        return areaSqm;
    }

    public void setAreaSqm(BigDecimal areaSqm) {
        this.areaSqm = areaSqm;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public void setUnitPrice(BigDecimal unitPrice) {
        this.unitPrice = unitPrice;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public int getQuantity() {
        return quantity;
    }

    public void setQuantity(int quantity) {
        this.quantity = quantity;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    public void setDurationMinutes(int durationMinutes) {
        this.durationMinutes = durationMinutes;
    }

    public int getLineMinutes() {
        return lineMinutes;
    }

    public void setLineMinutes(int lineMinutes) {
        this.lineMinutes = lineMinutes;
    }

    public boolean isExtra() {
        return isExtra;
    }

    public void setExtra(boolean extra) {
        isExtra = extra;
    }
}

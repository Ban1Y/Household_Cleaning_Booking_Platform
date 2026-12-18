package com.jingjia.server.command;

import java.time.LocalDateTime;

/**
 * {@code t_idempotency} 一行的 Java 投影。
 *
 * <p>占位态：{@code responseCode = 0}、{@code responseJson = "{}"}（仅在事务内存在）；
 * 完成态：业务动作跑完、响应回填好，与业务写入一起提交。
 */
public class IdempotencyRecord {

    public static final int PLACEHOLDER_RESPONSE_CODE = 0;
    public static final String PLACEHOLDER_RESPONSE_JSON = "{}";

    private Long id;
    private Long actorId;
    private String operation;
    private String idempotencyKey;
    private String requestHash;
    private Integer responseCode;
    private String responseLocation;
    private String responseJson;
    /** 业务主键（VARCHAR(64)，见 V1 DDL）。 */
    private String resourceId;
    /** 保留字段，净家恒为空。 */
    private LocalDateTime keepUntil;
    private LocalDateTime createdAt;

    public IdempotencyRecord() {
    }

    public IdempotencyRecord(Long actorId, String operation, String idempotencyKey, String requestHash) {
        this.actorId = actorId;
        this.operation = operation;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }

    public String getOperation() {
        return operation;
    }

    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public void setRequestHash(String requestHash) {
        this.requestHash = requestHash;
    }

    public Integer getResponseCode() {
        return responseCode;
    }

    public void setResponseCode(Integer responseCode) {
        this.responseCode = responseCode;
    }

    public String getResponseLocation() {
        return responseLocation;
    }

    public void setResponseLocation(String responseLocation) {
        this.responseLocation = responseLocation;
    }

    public String getResponseJson() {
        return responseJson;
    }

    public void setResponseJson(String responseJson) {
        this.responseJson = responseJson;
    }

    public String getResourceId() {
        return resourceId;
    }

    public void setResourceId(String resourceId) {
        this.resourceId = resourceId;
    }

    public LocalDateTime getKeepUntil() {
        return keepUntil;
    }

    public void setKeepUntil(LocalDateTime keepUntil) {
        this.keepUntil = keepUntil;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}

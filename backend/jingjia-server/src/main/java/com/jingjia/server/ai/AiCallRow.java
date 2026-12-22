package com.jingjia.server.ai;

import java.math.BigDecimal;

/** t_ai_call_log 插入投影。 */
public class AiCallRow {

    public Long id;
    public String scene;
    public Long actorId;
    public Long orderId;
    public Long quoteId;
    public String inputHash;
    public String promptVersion;
    public String modelId;
    public String documentVersions;
    public String outcome;
    public Integer latencyMs;
    public Integer promptTokens;
    public Integer completionTokens;
    public Integer totalTokens;
    public BigDecimal estimatedCostCny;
    public String errorCode;
}

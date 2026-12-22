package com.jingjia.server.ai;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;

@Mapper
public interface AiCallMapper {

    @Insert("INSERT INTO t_ai_call_log(scene, actor_id, order_id, quote_id, input_hash, prompt_version, "
            + "model_id, document_versions, outcome, latency_ms, prompt_tokens, completion_tokens, "
            + "total_tokens, estimated_cost_cny, error_code, created_at) VALUES(#{scene}, #{actorId}, "
            + "#{orderId}, #{quoteId}, #{inputHash}, #{promptVersion}, #{modelId}, "
            + "#{documentVersions,jdbcType=VARCHAR}, #{outcome}, #{latencyMs}, #{promptTokens}, "
            + "#{completionTokens}, #{totalTokens}, #{estimatedCostCny,jdbcType=DECIMAL}, #{errorCode}, "
            + "UTC_TIMESTAMP(3))")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(AiCallRow row);
}

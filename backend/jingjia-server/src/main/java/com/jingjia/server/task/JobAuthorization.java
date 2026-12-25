package com.jingjia.server.task;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/** 任务执行前、写结果前按持久化 actor 重新校验资源权限。 */
@Service
public class JobAuthorization {

    private final AccessMapper access;
    private final ObjectMapper json;

    public JobAuthorization(AccessMapper access, ObjectMapper json) {
        this.access = access;
        this.json = json;
    }

    public void require(JobRow job) {
        if (job == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        String role = access.role(job.actorId);
        if (role == null) {
            throw ApiException.of(ErrorCode.JOB_NOT_RETRYABLE);
        }
        boolean valid;
        try {
            var payload = json.readTree(job.payload);
            if ("KNOWLEDGE_INDEX".equals(job.type)) {
                String key = payload.has("documentKey")
                        ? payload.path("documentKey").asString()
                        : payload.path("document_key").asString();
                int version = payload.path("version").asInt(-1);
                valid = "ADMIN".equals(role)
                        && key != null && !key.isBlank()
                        && version >= 1
                        && access.document(job.id, key, version) != null;
            } else if ("QUOTE_ANALYSIS".equals(job.type)) {
                Long resourceQuoteId = parseLong(job.resourceId);
                QuoteAccess quote = resourceQuoteId == null ? null : access.quote(resourceQuoteId);
                OrderAccess order = quote == null ? null : access.order(quote.orderId);
                String payloadQuoteId = payloadPath(payload, "quoteId", "quote_id");
                Long payloadOrderId = payloadLong(payload, "orderId", "order_id");
                int payloadVersion = payload.has("quoteVersion")
                        ? payload.path("quoteVersion").asInt(-1)
                        : payload.path("quote_version").asInt(-1);
                String payloadHash = payload.has("contentHash")
                        ? payload.path("contentHash").asString(null)
                        : payload.path("content_hash").asString(null);
                Long payloadActorId = payload.has("actorId")
                        ? payloadLong(payload, "actorId", "actor_id")
                        : null;
                valid = quote != null && order != null
                        && (("EMPLOYER".equals(role) && order.employerId == job.actorId)
                        || ("CLEANER".equals(role) && order.cleanerId == job.actorId))
                        && String.valueOf(job.resourceId).equals(payloadQuoteId)
                        && (payloadOrderId == null || payloadOrderId == quote.orderId)
                        && (payloadActorId == null || payloadActorId == job.actorId)
                        && payloadVersion == quote.version
                        && quote.contentHash.equals(payloadHash);
            } else {
                valid = false;
            }
        } catch (RuntimeException e) {
            valid = false;
        }
        if (!valid) {
            throw ApiException.of(ErrorCode.JOB_NOT_RETRYABLE);
        }
    }

    private static Long parseLong(String raw) {
        try {
            return raw == null ? null : Long.parseLong(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String payloadPath(tools.jackson.databind.JsonNode payload,
                                      String camel, String snake) {
        tools.jackson.databind.JsonNode node = payload.get(camel);
        if (node == null || node.isNull()) {
            node = payload.get(snake);
        }
        return node == null || node.isNull() ? null : node.asString(null);
    }

    private static Long payloadLong(tools.jackson.databind.JsonNode payload,
                                    String camel, String snake) {
        tools.jackson.databind.JsonNode node = payload.get(camel);
        if (node == null || node.isNull()) {
            node = payload.get(snake);
        }
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            return node.isString() ? Long.parseLong(node.asString()) : node.asLong();
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static class QuoteAccess {
        public long orderId;
        public int version;
        public String contentHash;
    }

    public static class OrderAccess {
        public long employerId;
        public long cleanerId;
    }

    @Mapper
    public interface AccessMapper {

        @Select("SELECT role FROM t_user WHERE id = #{actor} AND enabled = 1 FOR SHARE")
        String role(@Param("actor") long actor);

        @Select("SELECT order_id, version, content_hash FROM t_order_quote WHERE id = #{id}")
        QuoteAccess quote(@Param("id") long id);

        @Select("SELECT employer_id, cleaner_id FROM t_service_order WHERE id = #{id} FOR SHARE")
        OrderAccess order(@Param("id") long id);

        @Select("SELECT id FROM t_knowledge_document WHERE latest_job_id = #{job} "
                + "AND document_key = #{key} AND version = #{version} FOR SHARE")
        Long document(@Param("job") long job,
                      @Param("key") String key,
                      @Param("version") int version);
    }
}

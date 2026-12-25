package com.jingjia.server.conversation;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ConversationMapper {

    String COLUMNS = "id, public_id, actor_id, facts, revision, claim_token, lease_until, "
            + "created_at, updated_at";

    class Row {
        public Long id;
        public Long actorId;
        public String publicId;
        public String facts;
        public String claimToken;
        public int revision;
        public LocalDateTime leaseUntil;
        public LocalDateTime createdAt;
        public LocalDateTime updatedAt;
    }

    class Turn {
        public Long id;
        public Long conversationId;
        public String requestKey;
        public String requestHash;
        public String messageText;
        public String status;
        public int attempts;
        public String responseJson;
        public String errorCode;
        public LocalDateTime createdAt;
        public LocalDateTime updatedAt;
    }

    @Select("SELECT role FROM t_user WHERE id = #{id} AND enabled = 1 FOR UPDATE")
    String lockActor(@Param("id") long id);

    @Select("SELECT UTC_TIMESTAMP(3)")
    LocalDateTime now();

    @Insert("INSERT INTO t_ai_conversation(public_id, actor_id, facts, created_at, updated_at) "
            + "VALUES(#{publicId}, #{actorId}, #{facts}, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int create(Row row);

    @Select("SELECT " + COLUMNS + " FROM t_ai_conversation "
            + "WHERE public_id = #{id} AND actor_id = #{actor} AND deleted = 0")
    Row find(@Param("id") String id, @Param("actor") long actor);

    @Select("SELECT COUNT(*) FROM t_ai_conversation "
            + "WHERE id = #{id} AND actor_id = #{actor} AND deleted = 0")
    int visible(@Param("id") long id, @Param("actor") long actor);

    @Select("SELECT " + COLUMNS + " FROM t_ai_conversation "
            + "WHERE public_id = #{id} AND actor_id = #{actor} AND deleted = 0 FOR UPDATE")
    Row lock(@Param("id") String id, @Param("actor") long actor);

    @Select("SELECT " + COLUMNS + " FROM t_ai_conversation "
            + "WHERE actor_id = #{actor} AND deleted = 0 "
            + "ORDER BY updated_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}")
    List<Row> list(@Param("actor") long actor, @Param("limit") int limit, @Param("offset") int offset);

    @Select("SELECT COUNT(*) FROM t_ai_conversation WHERE actor_id = #{actor} AND deleted = 0")
    long count(@Param("actor") long actor);

    @Select("SELECT COALESCE(SUM(t.attempts), 0) FROM t_ai_conversation_turn t "
            + "JOIN t_ai_conversation c ON c.id = t.conversation_id "
            + "WHERE c.actor_id = #{actor} "
            + "AND t.updated_at > TIMESTAMPADD(SECOND, -60, UTC_TIMESTAMP(3))")
    long recent(@Param("actor") long actor);

    @Select("SELECT COUNT(*) FROM t_ai_conversation_turn "
            + "WHERE conversation_id = #{id} AND status = 'SUCCEEDED'")
    long countSuccessfulTurns(@Param("id") long id);

    @Select("SELECT id, conversation_id, request_key, request_hash, message_text, status, "
            + "attempts, response_json, error_code, created_at "
            + "FROM t_ai_conversation_turn "
            + "WHERE conversation_id = #{id} AND request_key = #{key}")
    Turn turn(@Param("id") long id, @Param("key") String key);

    @Insert("INSERT INTO t_ai_conversation_turn(conversation_id, request_key, request_hash, "
            + "message_text, status, attempts, created_at, updated_at) VALUES(#{conversationId}, "
            + "#{requestKey}, #{requestHash}, #{messageText}, 'RUNNING', 1, UTC_TIMESTAMP(3), "
            + "UTC_TIMESTAMP(3))")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertTurn(Turn turn);

    @Update("UPDATE t_ai_conversation_turn SET status = 'FAILED', error_code = 'AI_UNAVAILABLE', "
            + "updated_at = UTC_TIMESTAMP(3) WHERE conversation_id = #{id} AND status = 'RUNNING'")
    int expireTurns(@Param("id") long id);

    @Update("UPDATE t_ai_conversation_turn SET status = 'RUNNING', attempts = attempts + 1, "
            + "error_code = NULL, updated_at = UTC_TIMESTAMP(3) "
            + "WHERE id = #{id} AND status = 'FAILED'")
    int retry(@Param("id") long id);

    @Update("UPDATE t_ai_conversation SET claim_token = #{token}, "
            + "lease_until = TIMESTAMPADD(SECOND, #{leaseSeconds}, UTC_TIMESTAMP(3)) "
            + "WHERE id = #{id} AND deleted = 0")
    int claim(@Param("id") long id, @Param("token") String token,
              @Param("leaseSeconds") int leaseSeconds);

    @Update("UPDATE t_ai_conversation SET facts = #{facts}, revision = revision + 1, "
            + "claim_token = NULL, lease_until = NULL, updated_at = UTC_TIMESTAMP(3) "
            + "WHERE id = #{id} AND claim_token = #{token} "
            + "AND lease_until > UTC_TIMESTAMP(3) AND deleted = 0")
    int complete(@Param("id") long id, @Param("token") String token,
                 @Param("facts") String facts);

    @Update("UPDATE t_ai_conversation_turn SET status = 'SUCCEEDED', response_json = #{result}, "
            + "error_code = NULL, updated_at = UTC_TIMESTAMP(3) "
            + "WHERE id = #{id} AND status = 'RUNNING'")
    int saveTurn(@Param("id") long id, @Param("result") String result);

    @Update("UPDATE t_ai_conversation SET claim_token = NULL, lease_until = NULL "
            + "WHERE id = #{id} AND claim_token = #{token}")
    int clearClaim(@Param("id") long id, @Param("token") String token);

    @Update("UPDATE t_ai_conversation_turn SET status = 'FAILED', error_code = #{code}, "
            + "updated_at = UTC_TIMESTAMP(3) WHERE id = #{id} AND status = 'RUNNING'")
    int failTurn(@Param("id") long id, @Param("code") String code);

    @Select("SELECT id, message_text, response_json, created_at FROM t_ai_conversation_turn "
            + "WHERE conversation_id = #{id} AND status = 'SUCCEEDED' ORDER BY id ASC LIMIT 100")
    List<Turn> history(@Param("id") long id);

    @Update("UPDATE t_ai_conversation SET deleted = 1, claim_token = NULL, lease_until = NULL "
            + "WHERE id = #{id} AND deleted = 0")
    int delete(@Param("id") long id);

    @Update("UPDATE t_ai_conversation_turn t JOIN t_ai_conversation c ON c.id = t.conversation_id "
            + "SET t.status = 'FAILED', t.error_code = 'AI_UNAVAILABLE', "
            + "t.updated_at = UTC_TIMESTAMP(3) "
            + "WHERE t.status = 'RUNNING' AND (c.claim_token IS NULL OR c.lease_until IS NULL "
            + "OR c.lease_until <= UTC_TIMESTAMP(3))")
    int reapExpiredTurns();

    @Update("UPDATE t_ai_conversation SET claim_token = NULL, lease_until = NULL "
            + "WHERE claim_token IS NOT NULL "
            + "AND (lease_until IS NULL OR lease_until <= UTC_TIMESTAMP(3))")
    int reapExpiredClaims();

    @Delete("DELETE FROM t_ai_conversation_turn WHERE conversation_id = #{id}")
    int deleteTurns(@Param("id") long id);
}

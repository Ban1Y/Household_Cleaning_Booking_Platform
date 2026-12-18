package com.jingjia.server.command;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * {@code t_idempotency} 的读写：插占位 → 回填成功响应 → 按作用域查。
 * 事务边界在执行器，不在这一层。
 */
@Mapper
public interface IdempotencyMapper {

    /**
     * 插入占位行。唯一约束 uk_idempotency_actor_op_key (actor_id, operation, idempotency_key)
     * 保证同一作用域同时只有一个请求能插入，撞键抛 DuplicateKeyException 由执行器处理。
     */
    @Insert("INSERT INTO t_idempotency "
            + "(actor_id, operation, idempotency_key, request_hash, response_code, response_location, "
            + " response_json, resource_id, keep_until, created_at) "
            + "VALUES (#{actorId}, #{operation}, #{idempotencyKey}, #{requestHash}, #{responseCode}, "
            + " #{responseLocation,jdbcType=VARCHAR}, #{responseJson}, #{resourceId,jdbcType=VARCHAR}, "
            + " #{keepUntil,jdbcType=TIMESTAMP}, #{createdAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertPlaceholder(IdempotencyRecord record);

    /** 把占位行补成完成态（按主键更新）。 */
    @Update("UPDATE t_idempotency SET "
            + " response_code = #{responseCode}, "
            + " response_location = #{responseLocation,jdbcType=VARCHAR}, "
            + " response_json = #{responseJson}, "
            + " resource_id = #{resourceId,jdbcType=VARCHAR}, "
            + " keep_until = #{keepUntil,jdbcType=TIMESTAMP} "
            + "WHERE id = #{id}")
    int complete(IdempotencyRecord record);

    /** 按作用域查成功记录；查不到返回 null。 */
    @Select("SELECT id, actor_id, operation, idempotency_key, request_hash, response_code, "
            + "response_location, response_json, resource_id, keep_until, created_at "
            + "FROM t_idempotency "
            + "WHERE actor_id = #{actorId} AND operation = #{operation} AND idempotency_key = #{key}")
    IdempotencyRecord findByScope(@Param("actorId") long actorId,
                                  @Param("operation") String operation,
                                  @Param("key") String key);
}

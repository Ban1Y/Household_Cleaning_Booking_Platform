package com.jingjia.server.order.exception;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderExceptionMapper {

    String COLUMNS = "id, type, order_id, request_id, requested_target_end, committed_end, "
            + "actual_finish, over_plan_minutes, recorded_at, resolved, created_at";

    String FILTER = "<where>"
            + "<if test='from != null'>AND recorded_at &gt;= #{from} AND recorded_at &lt; #{to}</if> "
            + "<if test='orderId != null'>AND order_id = #{orderId}</if> "
            + "<if test='resolved != null'>AND resolved = #{resolved}</if> "
            + "<if test='type != null'>AND type = #{type}</if>"
            + "</where>";

    @Insert("INSERT INTO t_order_exception (type, order_id, request_id, requested_target_end, "
            + "committed_end, actual_finish, over_plan_minutes, recorded_at, resolved, created_at) "
            + "VALUES (#{type}, #{orderId}, #{requestId}, #{requestedTargetEnd,jdbcType=TIMESTAMP}, "
            + "#{committedEnd,jdbcType=TIMESTAMP}, #{actualFinish,jdbcType=TIMESTAMP}, "
            + "#{overPlanMinutes,jdbcType=INTEGER}, #{recordedAt}, 0, #{createdAt}) "
            + "ON DUPLICATE KEY UPDATE id = id")
    int insertIfAbsent(OrderExceptionRow row);

    @Select("SELECT " + COLUMNS + " FROM t_order_exception "
            + "WHERE order_id = #{orderId} AND request_id = #{requestId} AND type = #{type}")
    OrderExceptionRow find(@Param("orderId") long orderId,
                           @Param("requestId") String requestId,
                           @Param("type") String type);

    @Select("<script>SELECT " + COLUMNS + " FROM t_order_exception " + FILTER
            + " ORDER BY recorded_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<OrderExceptionRow> list(@Param("orderId") Long orderId,
                                 @Param("resolved") Boolean resolved,
                                 @Param("type") String type,
                                 @Param("from") LocalDateTime from,
                                 @Param("to") LocalDateTime to,
                                 @Param("limit") int limit,
                                 @Param("offset") int offset);

    @Select("<script>SELECT COUNT(*) FROM t_order_exception " + FILTER + "</script>")
    long count(@Param("orderId") Long orderId,
               @Param("resolved") Boolean resolved,
               @Param("type") String type,
               @Param("from") LocalDateTime from,
               @Param("to") LocalDateTime to);
}

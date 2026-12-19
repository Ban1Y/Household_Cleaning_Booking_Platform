package com.jingjia.server.order.lifecycle;

import com.jingjia.server.cleaner.CleanerAccountRow;
import com.jingjia.server.order.OrderOperationRow;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.OrderStateLogRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderLifecycleMapper {

    String COLUMNS = "id, order_no, employer_id, house_id, cleaner_id, state, row_version, "
            + "service_start, occupied_start, committed_end, effective_end, reservation_active, "
            + "pending_quote_id, approved_quote_id, quote_seq, accept_deadline, booking_items_json, "
            + "rules_snapshot_json, raw_input, address_snapshot, house_label_snapshot, layout_snapshot, "
            + "area_sqm_snapshot, ai_parse_id, actual_start, actual_finish, service_result, "
            + "created_at, updated_at";

    String CLEANER_COLUMNS = "user_id, display_name, enabled, commute_minutes, schedule_version, "
            + "qualification_status, health_cert_valid_until, qualification_reviewed_at, created_at, updated_at";

    @Select("SELECT " + COLUMNS + " FROM t_service_order WHERE id = #{id}")
    OrderRow find(@Param("id") long id);

    @Select("SELECT " + CLEANER_COLUMNS + " FROM t_cleaner WHERE user_id = #{id} FOR UPDATE")
    CleanerAccountRow lockCleaner(@Param("id") long id);

    @Select("SELECT " + COLUMNS + " FROM t_service_order WHERE id = #{id} FOR UPDATE")
    OrderRow lockOrder(@Param("id") long id);

    @Select("SELECT UTC_TIMESTAMP(3)")
    LocalDateTime dbNowUtc();

    @Update("UPDATE t_service_order SET state = #{state}, row_version = row_version + 1, "
            + "reservation_active = #{active}, updated_at = #{now} "
            + "WHERE id = #{id} AND state = #{oldState} AND row_version = #{version}")
    int transition(@Param("id") long id,
                   @Param("oldState") String oldState,
                   @Param("version") int version,
                   @Param("state") String state,
                   @Param("active") boolean active,
                   @Param("now") LocalDateTime now);

    @Insert("INSERT INTO t_order_state_log (order_id, from_state, to_state, action, actor_id, request_id, created_at) "
            + "VALUES (#{orderId}, #{fromState,jdbcType=VARCHAR}, #{toState}, #{action}, #{actorId}, "
            + "#{requestId}, #{createdAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertStateLog(OrderStateLogRow row);

    @Insert("INSERT INTO t_order_operation (order_id, action, quote_id, actor_id, payload_summary, request_id, created_at) "
            + "VALUES (#{orderId}, #{action}, #{quoteId,jdbcType=BIGINT}, #{actorId}, #{payloadSummary}, "
            + "#{requestId}, #{createdAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertOperation(OrderOperationRow row);

    @Select("SELECT COUNT(*) FROM t_order_state_log WHERE order_id = #{orderId} AND action = 'expireAccept'")
    int countExpireAcceptLog(@Param("orderId") long orderId);

    @Select("SELECT id FROM t_service_order WHERE state = 'RESERVED' AND accept_deadline < UTC_TIMESTAMP(3) "
            + "ORDER BY accept_deadline ASC, id ASC LIMIT 100")
    List<Long> expiredAcceptCandidates();

    @Select("SELECT id FROM t_user WHERE login_name = 'system_scheduler'")
    Long systemSchedulerId();
}

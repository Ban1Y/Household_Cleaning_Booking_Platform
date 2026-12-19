package com.jingjia.server.order.booking;

import com.jingjia.server.catalog.ServiceItemTierRow;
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
public interface OrderMapper {

    String CLEANER_COLUMNS = "user_id, display_name, enabled, commute_minutes, schedule_version, "
            + "qualification_status, health_cert_valid_until, qualification_reviewed_at, created_at, updated_at";

    /** 锁阿姨资源行（强制锁顺序第一步）。不混入 enabled 条件，保证仍能锁住已停用阿姨以释放占用。 */
    @Select("SELECT " + CLEANER_COLUMNS + " FROM t_cleaner WHERE user_id = #{id} FOR UPDATE")
    CleanerAccountRow lockCleaner(@Param("id") long id);

    @Select("SELECT UTC_TIMESTAMP(3)")
    LocalDateTime dbNowUtc();

    @Select("SELECT id FROM t_ai_call_log WHERE id = #{id} AND scene = 'BOOKING_DRAFT' "
            + "AND actor_id = #{actorId} AND outcome = 'SUCCEEDED' FOR SHARE")
    Long findOwnedBookingParse(@Param("id") long id, @Param("actorId") long actorId);

    @Select("<script>SELECT id, code, name, pricing_mode, currency, enabled, version "
            + "FROM t_service_item WHERE id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "ORDER BY id ASC FOR SHARE</script>")
    List<CatalogItemRow> findCatalogForShare(@Param("ids") List<Long> ids);

    @Select("<script>SELECT id, item_id, tier_no, min_area_sqm, max_area_sqm, price, duration_minutes "
            + "FROM t_service_item_tier WHERE item_id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "ORDER BY item_id ASC, tier_no ASC FOR SHARE</script>")
    List<ServiceItemTierRow> findTiersForShare(@Param("ids") List<Long> ids);

    @Select("SELECT COUNT(*) FROM t_cleaner_window "
            + "WHERE cleaner_id = #{cleanerId} AND window_start <= #{occupiedStart} "
            + "AND window_end >= #{committedEnd}")
    int countWindowsCovering(@Param("cleanerId") long cleanerId,
                             @Param("occupiedStart") LocalDateTime occupiedStart,
                             @Param("committedEnd") LocalDateTime committedEnd);

    @Select("SELECT COUNT(*) FROM t_service_order WHERE cleaner_id = #{cleanerId} "
            + "AND reservation_active = 1 AND occupied_start < #{effectiveEnd} "
            + "AND effective_end > #{occupiedStart}")
    int countActiveConflicts(@Param("cleanerId") long cleanerId,
                             @Param("occupiedStart") LocalDateTime occupiedStart,
                             @Param("effectiveEnd") LocalDateTime effectiveEnd);

    @Insert("INSERT INTO t_service_order (order_no, employer_id, house_id, cleaner_id, state, row_version, "
            + "service_start, occupied_start, committed_end, effective_end, reservation_active, "
            + "pending_quote_id, approved_quote_id, quote_seq, accept_deadline, booking_items_json, "
            + "rules_snapshot_json, raw_input, address_snapshot, house_label_snapshot, layout_snapshot, "
            + "area_sqm_snapshot, ai_parse_id, actual_start, actual_finish, service_result, "
            + "created_at, updated_at) VALUES ("
            + "#{orderNo}, #{employerId}, #{houseId}, #{cleanerId}, #{state}, #{rowVersion}, "
            + "#{serviceStart}, #{occupiedStart}, #{committedEnd}, #{effectiveEnd}, #{reservationActive}, "
            + "#{pendingQuoteId,jdbcType=BIGINT}, #{approvedQuoteId,jdbcType=BIGINT}, #{quoteSeq}, "
            + "#{acceptDeadline}, #{bookingItemsJson}, #{rulesSnapshotJson}, #{rawInput}, "
            + "#{addressSnapshot}, #{houseLabelSnapshot}, #{layoutSnapshot}, #{areaSqmSnapshot}, "
            + "#{aiParseId,jdbcType=BIGINT}, #{actualStart,jdbcType=TIMESTAMP}, "
            + "#{actualFinish,jdbcType=TIMESTAMP}, #{serviceResult,jdbcType=VARCHAR}, "
            + "#{createdAt}, #{updatedAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertOrder(OrderRow row);

    @Update("UPDATE t_service_order SET order_no = #{orderNo} WHERE id = #{id}")
    int updateOrderNo(@Param("id") long id, @Param("orderNo") String orderNo);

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

    @Select("SELECT COUNT(*) FROM t_service_order WHERE id = #{orderId} AND employer_id = #{employerId}")
    long countForEmployer(@Param("orderId") long orderId, @Param("employerId") long employerId);
}

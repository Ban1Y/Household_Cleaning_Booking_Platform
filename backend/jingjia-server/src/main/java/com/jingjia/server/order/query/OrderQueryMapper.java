package com.jingjia.server.order.query;

import com.jingjia.server.order.OrderOperationRow;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.OrderStateLogRow;
import com.jingjia.server.order.exception.OrderExceptionRow;
import com.jingjia.server.order.quote.QuoteItemRow;
import com.jingjia.server.review.ReviewRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OrderQueryMapper {

    String COLUMNS = "id, order_no, employer_id, house_id, cleaner_id, state, row_version, "
            + "service_start, occupied_start, committed_end, effective_end, reservation_active, "
            + "pending_quote_id, approved_quote_id, quote_seq, accept_deadline, booking_items_json, "
            + "rules_snapshot_json, raw_input, address_snapshot, house_label_snapshot, layout_snapshot, "
            + "area_sqm_snapshot, ai_parse_id, actual_start, actual_finish, service_result, "
            + "created_at, updated_at";

    String FILTER = " WHERE <choose><when test='employer'>employer_id</when>"
            + "<otherwise>cleaner_id</otherwise></choose> = #{actor} "
            + "<if test='states != null'> AND state IN "
            + "<foreach collection='states' item='s' open='(' separator=',' close=')'>#{s}</foreach>"
            + "</if> "
            + "<if test='startFrom != null'> AND service_start &gt;= #{startFrom}</if> "
            + "<if test='endExclusive != null'> AND service_start &lt; #{endExclusive}</if> ";

    @Select("SELECT " + COLUMNS + " FROM t_service_order WHERE id = #{id}")
    OrderRow find(@Param("id") long id);

    @Select("<script>SELECT " + COLUMNS + " FROM t_service_order " + FILTER
            + "ORDER BY created_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<OrderRow> listForActor(@Param("actor") long actor,
                                @Param("employer") boolean employer,
                                @Param("states") List<String> states,
                                @Param("startFrom") LocalDateTime startFrom,
                                @Param("endExclusive") LocalDateTime endExclusive,
                                @Param("limit") int limit,
                                @Param("offset") int offset);

    @Select("<script>SELECT COUNT(*) FROM t_service_order " + FILTER + "</script>")
    long countForActor(@Param("actor") long actor,
                       @Param("employer") boolean employer,
                       @Param("states") List<String> states,
                       @Param("startFrom") LocalDateTime startFrom,
                       @Param("endExclusive") LocalDateTime endExclusive);

    @Select("SELECT " + COLUMNS + " FROM t_service_order "
            + "ORDER BY created_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}")
    List<OrderRow> listAll(@Param("limit") int limit, @Param("offset") int offset);

    @Select("SELECT COUNT(*) FROM t_service_order")
    long countAll();

    @Select("SELECT id, order_id, from_state, to_state, action, actor_id, request_id, created_at "
            + "FROM t_order_state_log WHERE order_id = #{orderId} ORDER BY id ASC")
    List<OrderStateLogRow> findStateLogs(@Param("orderId") long orderId);

    @Select("SELECT id, order_id, action, quote_id, actor_id, payload_summary, request_id, created_at "
            + "FROM t_order_operation WHERE order_id = #{orderId} ORDER BY id ASC")
    List<OrderOperationRow> findOperations(@Param("orderId") long orderId);

    @Select("SELECT id, type, order_id, request_id, requested_target_end, committed_end, actual_finish, "
            + "over_plan_minutes, recorded_at, resolved, created_at "
            + "FROM t_order_exception WHERE order_id = #{orderId} ORDER BY id ASC")
    List<OrderExceptionRow> findExceptions(@Param("orderId") long orderId);

    @Select("SELECT id, order_id, employer_id, cleaner_id, rating, content, tags, anonymous, created_at "
            + "FROM t_order_review WHERE order_id = #{orderId}")
    ReviewRow findReview(@Param("orderId") long orderId);

    @Select("SELECT version FROM t_order_quote WHERE id = #{quoteId} AND order_id = #{orderId}")
    Integer findQuoteVersion(@Param("quoteId") long quoteId, @Param("orderId") long orderId);

    @Select("SELECT line_key, source_item_id, name_snapshot, pricing_mode, area_sqm, unit_price, "
            + "currency, quantity, duration_minutes, line_minutes, is_extra "
            + "FROM t_order_quote_item WHERE quote_id = #{quoteId} ORDER BY line_key ASC")
    List<QuoteItemRow> findQuoteItems(@Param("quoteId") long quoteId);
}

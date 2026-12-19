package com.jingjia.server.order.quote;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface QuoteMapper {

    String QUOTE_COLUMNS = "id, order_id, version, purpose, base_approved_quote_id, status, "
            + "currency, total_amount, total_minutes, added_minutes, target_end, expires_at, "
            + "submitted_by, submitted_at, confirmed_by, confirmed_at, terminal_reason, "
            + "content_hash, created_at, updated_at";

    @Insert("INSERT INTO t_order_quote (order_id, version, purpose, base_approved_quote_id, status, "
            + "currency, total_amount, total_minutes, added_minutes, target_end, expires_at, "
            + "submitted_by, submitted_at, confirmed_by, confirmed_at, terminal_reason, "
            + "content_hash, created_at, updated_at) VALUES ("
            + "#{orderId}, #{version}, #{purpose}, #{baseApprovedQuoteId,jdbcType=BIGINT}, #{status}, "
            + "#{currency}, #{totalAmount}, #{totalMinutes}, #{addedMinutes}, #{targetEnd}, #{expiresAt}, "
            + "#{submittedBy}, #{submittedAt}, #{confirmedBy,jdbcType=BIGINT}, "
            + "#{confirmedAt,jdbcType=TIMESTAMP}, #{terminalReason,jdbcType=VARCHAR}, "
            + "#{contentHash}, #{createdAt}, #{updatedAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertQuote(QuoteRow row);

    @Insert("INSERT INTO t_order_quote_item (quote_id, line_key, source_item_id, name_snapshot, "
            + "pricing_mode, area_sqm, unit_price, currency, quantity, duration_minutes, "
            + "line_minutes, is_extra, created_at) VALUES ("
            + "#{quoteId}, #{item.lineKey}, #{item.serviceItemId}, #{item.nameSnapshot}, "
            + "#{item.pricingMode}, #{item.areaSqm}, #{item.unitPrice}, #{item.currency}, "
            + "#{item.quantity}, #{item.durationMinutes}, #{item.lineMinutes}, #{item.isExtra}, "
            + "#{createdAt})")
    int insertItem(@Param("quoteId") long quoteId,
                   @Param("item") QuoteItemSnapshot item,
                   @Param("createdAt") LocalDateTime createdAt);

    @Select("SELECT " + QUOTE_COLUMNS + " FROM t_order_quote WHERE order_id = #{orderId} AND id = #{quoteId}")
    QuoteRow find(@Param("orderId") long orderId, @Param("quoteId") long quoteId);

    @Select("SELECT " + QUOTE_COLUMNS + " FROM t_order_quote "
            + "WHERE order_id = #{orderId} AND id = #{quoteId} FOR UPDATE")
    QuoteRow lock(@Param("orderId") long orderId, @Param("quoteId") long quoteId);

    @Select("SELECT line_key, source_item_id, name_snapshot, pricing_mode, area_sqm, unit_price, "
            + "currency, quantity, duration_minutes, line_minutes, is_extra "
            + "FROM t_order_quote_item WHERE quote_id = #{quoteId} ORDER BY line_key ASC")
    List<QuoteItemRow> findItems(@Param("quoteId") long quoteId);

    @Select("SELECT " + QUOTE_COLUMNS + " FROM t_order_quote "
            + "WHERE order_id = #{orderId} ORDER BY version DESC, id DESC LIMIT #{limit} OFFSET #{offset}")
    List<QuoteRow> list(@Param("orderId") long orderId,
                        @Param("limit") int limit,
                        @Param("offset") int offset);

    @Select("SELECT COUNT(*) FROM t_order_quote WHERE order_id = #{orderId}")
    long count(@Param("orderId") long orderId);

    @Select("SELECT COUNT(*) FROM t_service_order WHERE cleaner_id = #{cleanerId} "
            + "AND id <> #{orderId} AND reservation_active = 1 "
            + "AND occupied_start < #{effectiveEnd} AND effective_end > #{occupiedStart}")
    int countActiveConflictsExcluding(@Param("cleanerId") long cleanerId,
                                      @Param("orderId") long orderId,
                                      @Param("occupiedStart") LocalDateTime occupiedStart,
                                      @Param("effectiveEnd") LocalDateTime effectiveEnd);

    @Update("UPDATE t_service_order SET state = #{state}, "
            + "approved_quote_id = #{approvedQuoteId,jdbcType=BIGINT}, "
            + "pending_quote_id = #{pendingQuoteId,jdbcType=BIGINT}, "
            + "effective_end = #{effectiveEnd}, quote_seq = #{quoteSeq}, "
            + "row_version = row_version + 1, updated_at = #{now} "
            + "WHERE id = #{id} AND row_version = #{version}")
    int updateOrderOnQuote(@Param("id") long id,
                           @Param("version") int version,
                           @Param("state") String state,
                           @Param("approvedQuoteId") Long approvedQuoteId,
                           @Param("pendingQuoteId") Long pendingQuoteId,
                           @Param("effectiveEnd") LocalDateTime effectiveEnd,
                           @Param("quoteSeq") int quoteSeq,
                           @Param("now") LocalDateTime now);

    @Update("UPDATE t_order_quote SET status = 'SUPERSEDED', terminal_reason = 'SUPERSEDED', "
            + "updated_at = #{now} WHERE id = #{id} AND status = 'PENDING'")
    int supersede(@Param("id") long id, @Param("now") LocalDateTime now);

    @Update("UPDATE t_order_quote SET status = 'CONFIRMED', confirmed_by = #{actorId}, "
            + "confirmed_at = #{now}, terminal_reason = NULL, updated_at = #{now} "
            + "WHERE id = #{id} AND status = 'PENDING'")
    int confirm(@Param("id") long id, @Param("actorId") long actorId,
                @Param("now") LocalDateTime now);

    @Update("UPDATE t_order_quote SET status = 'REJECTED', confirmed_by = NULL, confirmed_at = NULL, "
            + "terminal_reason = #{reason}, updated_at = #{now} "
            + "WHERE id = #{id} AND status = 'PENDING'")
    int reject(@Param("id") long id, @Param("reason") String reason,
               @Param("now") LocalDateTime now);

    @Update("UPDATE t_order_quote SET status = 'WITHDRAWN', confirmed_by = NULL, confirmed_at = NULL, "
            + "terminal_reason = 'WITHDRAWN', updated_at = #{now} "
            + "WHERE id = #{id} AND status = 'PENDING'")
    int withdraw(@Param("id") long id, @Param("now") LocalDateTime now);

    @Update("UPDATE t_order_quote SET status = 'EXPIRED', confirmed_by = NULL, confirmed_at = NULL, "
            + "terminal_reason = 'EXPIRED', updated_at = #{now} "
            + "WHERE id = #{id} AND status = 'PENDING'")
    int expire(@Param("id") long id, @Param("now") LocalDateTime now);

    @Select("SELECT " + QUOTE_COLUMNS + " FROM t_order_quote "
            + "WHERE status = 'PENDING' AND expires_at < UTC_TIMESTAMP(3) "
            + "ORDER BY expires_at ASC, id ASC LIMIT 100")
    List<QuoteRow> expiredCandidates();
}

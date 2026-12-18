package com.jingjia.server.availability;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AvailabilityMapper {

    @Select("<script>SELECT c.user_id AS cleaner_id, c.display_name, c.commute_minutes, "
            + "COALESCE(r.rating_count, 0) AS rating_count, r.rating_avg "
            + "FROM t_cleaner c "
            + "LEFT JOIN (SELECT cleaner_id, COUNT(*) AS rating_count, ROUND(AVG(rating), 2) AS rating_avg "
            + "FROM t_order_review GROUP BY cleaner_id) r ON r.cleaner_id = c.user_id "
            + "WHERE c.enabled = 1 AND c.qualification_status = 'APPROVED' "
            + "AND c.health_cert_valid_until IS NOT NULL AND c.health_cert_valid_until >= #{today} "
            + "<if test='cleanerId != null'> AND c.user_id = #{cleanerId}</if> "
            + "ORDER BY c.user_id ASC</script>")
    List<CleanerRow> listQualifiedCleaners(@Param("today") LocalDate today,
                                           @Param("cleanerId") Long cleanerId);

    @Select("SELECT window_start, window_end FROM t_cleaner_window "
            + "WHERE cleaner_id = #{cleanerId} "
            + "AND window_start < #{rangeEnd} AND window_end > #{rangeStart} "
            + "ORDER BY window_start ASC, window_end ASC")
    List<WindowRow> findWindows(@Param("cleanerId") long cleanerId,
                                @Param("rangeStart") LocalDateTime rangeStart,
                                @Param("rangeEnd") LocalDateTime rangeEnd);

    @Select("SELECT occupied_start, effective_end FROM t_service_order "
            + "WHERE cleaner_id = #{cleanerId} AND reservation_active = 1 "
            + "AND occupied_start < #{upperBound} AND effective_end > #{lowerBound} "
            + "ORDER BY occupied_start ASC, effective_end ASC")
    List<OccupiedRow> findActiveReservations(@Param("cleanerId") long cleanerId,
                                             @Param("lowerBound") LocalDateTime lowerBound,
                                             @Param("upperBound") LocalDateTime upperBound);

    @Select("<script>SELECT id, pricing_mode, enabled FROM t_service_item WHERE id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
            + "</script>")
    List<CatalogItemRow> findCatalogItems(@Param("ids") List<Long> ids);
}

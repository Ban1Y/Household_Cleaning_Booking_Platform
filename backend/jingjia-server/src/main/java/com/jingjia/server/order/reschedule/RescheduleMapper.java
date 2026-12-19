package com.jingjia.server.order.reschedule;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface RescheduleMapper {

    @Select("SELECT COUNT(*) FROM t_cleaner_window "
            + "WHERE cleaner_id = #{cleanerId} AND window_start <= #{occupiedStart} "
            + "AND window_end >= #{committedEnd}")
    int countWindowsCovering(@Param("cleanerId") long cleanerId,
                             @Param("occupiedStart") LocalDateTime occupiedStart,
                             @Param("committedEnd") LocalDateTime committedEnd);

    @Select("SELECT COUNT(*) FROM t_service_order WHERE cleaner_id = #{cleanerId} "
            + "AND reservation_active = 1 AND id <> #{orderId} "
            + "AND occupied_start < #{effectiveEnd} AND effective_end > #{occupiedStart}")
    int countActiveConflictsExcluding(@Param("cleanerId") long cleanerId,
                                      @Param("orderId") long orderId,
                                      @Param("occupiedStart") LocalDateTime occupiedStart,
                                      @Param("effectiveEnd") LocalDateTime effectiveEnd);

    @Update("UPDATE t_service_order SET service_start = #{serviceStart}, occupied_start = #{occupiedStart}, "
            + "committed_end = #{committedEnd}, effective_end = #{effectiveEnd}, "
            + "accept_deadline = #{acceptDeadline}, row_version = row_version + 1, updated_at = #{now} "
            + "WHERE id = #{id} AND row_version = #{expectedVersion}")
    int update(@Param("id") long id,
               @Param("expectedVersion") int expectedVersion,
               @Param("serviceStart") LocalDateTime serviceStart,
               @Param("occupiedStart") LocalDateTime occupiedStart,
               @Param("committedEnd") LocalDateTime committedEnd,
               @Param("effectiveEnd") LocalDateTime effectiveEnd,
               @Param("acceptDeadline") LocalDateTime acceptDeadline,
               @Param("now") LocalDateTime now);
}

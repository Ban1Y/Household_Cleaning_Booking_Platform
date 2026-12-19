package com.jingjia.server.order.extension;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface ExtensionMapper {

    @Select("SELECT COUNT(*) FROM t_cleaner_window "
            + "WHERE cleaner_id = #{cleanerId} AND window_start <= #{occupiedStart} "
            + "AND window_end >= #{targetEnd}")
    int countWindowsCovering(@Param("cleanerId") long cleanerId,
                             @Param("occupiedStart") LocalDateTime occupiedStart,
                             @Param("targetEnd") LocalDateTime targetEnd);

    @Select("SELECT COUNT(*) FROM t_service_order WHERE cleaner_id = #{cleanerId} "
            + "AND id <> #{orderId} AND reservation_active = 1 "
            + "AND occupied_start < #{targetEnd} AND effective_end > #{occupiedStart}")
    int countActiveConflictsExcluding(@Param("cleanerId") long cleanerId,
                                      @Param("orderId") long orderId,
                                      @Param("occupiedStart") LocalDateTime occupiedStart,
                                      @Param("targetEnd") LocalDateTime targetEnd);

    @Update("UPDATE t_service_order SET committed_end = #{targetEnd}, "
            + "effective_end = #{effectiveEnd}, row_version = row_version + 1, updated_at = #{now} "
            + "WHERE id = #{id} AND row_version = #{version}")
    int extend(@Param("id") long id,
               @Param("version") int version,
               @Param("targetEnd") LocalDateTime targetEnd,
               @Param("effectiveEnd") LocalDateTime effectiveEnd,
               @Param("now") LocalDateTime now);
}

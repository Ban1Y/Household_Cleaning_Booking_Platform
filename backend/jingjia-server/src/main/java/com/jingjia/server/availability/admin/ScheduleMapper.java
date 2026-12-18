package com.jingjia.server.availability.admin;

import com.jingjia.server.availability.OccupiedRow;
import com.jingjia.server.availability.WindowRow;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ScheduleMapper {

    String COLUMNS = "user_id AS cleaner_id, display_name, enabled, qualification_status, "
            + "health_cert_valid_until, schedule_version";

    @Select("SELECT " + COLUMNS + " FROM t_cleaner WHERE user_id = #{id}")
    ScheduleRow find(@Param("id") long id);

    @Select("SELECT " + COLUMNS + " FROM t_cleaner WHERE user_id = #{id} FOR UPDATE")
    ScheduleRow lock(@Param("id") long id);

    String FILTER = "<where><if test='enabled != null'>enabled = #{enabled}</if></where>";

    @Select("<script>SELECT " + COLUMNS + " FROM t_cleaner " + FILTER
            + " ORDER BY user_id ASC LIMIT #{limit} OFFSET #{offset}</script>")
    List<ScheduleRow> list(@Param("enabled") Boolean enabled,
                           @Param("limit") int limit,
                           @Param("offset") int offset);

    @Select("<script>SELECT COUNT(*) FROM t_cleaner " + FILTER + "</script>")
    long count(@Param("enabled") Boolean enabled);

    @Select("SELECT window_start, window_end FROM t_cleaner_window "
            + "WHERE cleaner_id = #{id} ORDER BY window_start ASC, window_end ASC")
    List<WindowRow> windows(@Param("id") long id);

    @Select("SELECT occupied_start, effective_end FROM t_service_order "
            + "WHERE cleaner_id = #{id} AND reservation_active = 1")
    List<OccupiedRow> reservations(@Param("id") long id);

    @Delete("DELETE FROM t_cleaner_window WHERE cleaner_id = #{id} "
            + "AND window_start < #{end} AND window_end > #{start}")
    int removeRange(@Param("id") long id,
                    @Param("start") LocalDateTime start,
                    @Param("end") LocalDateTime end);

    @Insert("INSERT INTO t_cleaner_window (cleaner_id, window_start, window_end, created_at, updated_at) "
            + "VALUES (#{id}, #{start}, #{end}, #{now}, #{now})")
    int insert(@Param("id") long id,
               @Param("start") LocalDateTime start,
               @Param("end") LocalDateTime end,
               @Param("now") LocalDateTime now);

    @Update("UPDATE t_cleaner SET schedule_version = schedule_version + 1, updated_at = #{now} "
            + "WHERE user_id = #{id} AND schedule_version = #{version}")
    int advance(@Param("id") long id,
                @Param("version") int version,
                @Param("now") LocalDateTime now);
}

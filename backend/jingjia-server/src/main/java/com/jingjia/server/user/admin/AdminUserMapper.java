package com.jingjia.server.user.admin;

import com.jingjia.common.identity.Role;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AdminUserMapper {

    String COLUMNS = "u.id AS user_id, u.login_name, u.role, u.enabled, u.admin_version, "
            + "u.created_at, u.updated_at, c.display_name AS cleaner_name, "
            + "c.qualification_status, c.health_cert_valid_until";
    String FROM = "FROM t_user u LEFT JOIN t_cleaner c ON c.user_id = u.id ";
    String FILTER = "<where>"
            + "<if test=\"keyword != null and keyword != ''\">"
            + " AND (LOCATE(#{keyword}, u.login_name) > 0 "
            + "OR (c.display_name IS NOT NULL AND LOCATE(#{keyword}, c.display_name) > 0))"
            + "</if>"
            + "<if test=\"role != null\"> AND u.role = #{role}</if>"
            + "<if test=\"enabled != null\"> AND u.enabled = #{enabled}</if>"
            + "</where>";

    @Select("<script>SELECT " + COLUMNS + " " + FROM + FILTER
            + " ORDER BY u.id ASC LIMIT #{limit} OFFSET #{offset}</script>")
    List<AdminUserRow> list(@Param("keyword") String keyword,
                            @Param("role") String role,
                            @Param("enabled") Boolean enabled,
                            @Param("limit") int limit,
                            @Param("offset") int offset);

    @Select("<script>SELECT COUNT(*) " + FROM + FILTER + "</script>")
    long count(@Param("keyword") String keyword,
               @Param("role") String role,
               @Param("enabled") Boolean enabled);

    @Select("SELECT " + COLUMNS + " " + FROM + " WHERE u.id = #{id}")
    AdminUserRow find(@Param("id") long id);

    @Select("SELECT u.id AS user_id, u.login_name, u.role, u.enabled, u.admin_version, "
            + "u.created_at, u.updated_at FROM t_user u WHERE u.id = #{id} FOR UPDATE")
    AdminUserRow lockUser(@Param("id") long id);

    @Select("SELECT user_id, display_name, enabled, qualification_status, health_cert_valid_until "
            + "FROM t_cleaner WHERE user_id = #{id} FOR UPDATE")
    CleanerStateRow lockCleaner(@Param("id") long id);

    @Select("SELECT COUNT(*) FROM t_service_order "
            + "WHERE (employer_id = #{id} OR cleaner_id = #{id}) "
            + "AND state NOT IN ('CLOSED', 'CANCELLED')")
    long countUnclosedOrders(@Param("id") long id);

    @Insert("INSERT INTO t_cleaner (user_id, display_name, enabled, commute_minutes, schedule_version, "
            + "qualification_status, health_cert_valid_until, qualification_reviewed_at, created_at, updated_at) "
            + "VALUES (#{id}, #{name}, #{enabled}, 30, 1, 'UNVERIFIED', NULL, NULL, #{now}, #{now})")
    int insertCleaner(@Param("id") long id,
                      @Param("name") String name,
                      @Param("enabled") boolean enabled,
                      @Param("now") LocalDateTime now);

    @Update("UPDATE t_cleaner SET display_name = #{name}, enabled = #{enabled}, updated_at = #{now} "
            + "WHERE user_id = #{id}")
    int updateCleaner(@Param("id") long id,
                      @Param("name") String name,
                      @Param("enabled") boolean enabled,
                      @Param("now") LocalDateTime now);

    @Update("UPDATE t_user SET role = #{role}, enabled = #{enabled}, "
            + "admin_version = admin_version + 1, updated_at = #{now} "
            + "WHERE id = #{id} AND admin_version = #{expectedVersion}")
    int updateUser(@Param("id") long id,
                   @Param("role") Role role,
                   @Param("enabled") boolean enabled,
                   @Param("expectedVersion") int expectedVersion,
                   @Param("now") LocalDateTime now);

    @Insert("INSERT INTO t_user_access_change (actor_id, user_id, previous_role, new_role, "
            + "previous_enabled, new_enabled, request_id, created_at) "
            + "VALUES (#{actorId}, #{userId}, #{previousRole}, #{newRole}, "
            + "#{previousEnabled}, #{newEnabled}, #{requestId}, #{now})")
    int insertAudit(@Param("actorId") long actorId,
                    @Param("userId") long userId,
                    @Param("previousRole") Role previousRole,
                    @Param("newRole") Role newRole,
                    @Param("previousEnabled") boolean previousEnabled,
                    @Param("newEnabled") boolean newEnabled,
                    @Param("requestId") String requestId,
                    @Param("now") LocalDateTime now);
}

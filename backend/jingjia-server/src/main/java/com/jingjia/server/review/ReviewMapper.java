package com.jingjia.server.review;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ReviewMapper {

    String COLUMNS = "id, order_id, employer_id, cleaner_id, rating, content, tags, anonymous, created_at";

    @Insert("INSERT INTO t_order_review (order_id, employer_id, cleaner_id, rating, content, tags, "
            + "anonymous, created_at) VALUES (#{orderId}, #{employerId}, #{cleanerId}, #{rating}, "
            + "#{content,jdbcType=VARCHAR}, #{tags}, #{anonymous}, #{createdAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(ReviewRow row);

    @Select("SELECT " + COLUMNS + " FROM t_order_review WHERE order_id = #{orderId}")
    ReviewRow findByOrder(@Param("orderId") long orderId);

    @Select("SELECT " + COLUMNS + " FROM t_order_review WHERE order_id = #{orderId} FOR UPDATE")
    ReviewRow lockByOrder(@Param("orderId") long orderId);

    @Select("SELECT " + COLUMNS + " FROM t_order_review WHERE cleaner_id = #{cleanerId} "
            + "ORDER BY created_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}")
    List<ReviewRow> listByCleaner(@Param("cleanerId") long cleanerId,
                                  @Param("limit") int limit,
                                  @Param("offset") int offset);

    @Select("SELECT COUNT(*) FROM t_order_review WHERE cleaner_id = #{cleanerId}")
    long countByCleaner(@Param("cleanerId") long cleanerId);

    @Select("SELECT COUNT(*) FROM t_cleaner c JOIN t_user u ON u.id = c.user_id "
            + "WHERE c.user_id = #{cleanerId} AND u.role = 'CLEANER'")
    int countCleaner(@Param("cleanerId") long cleanerId);
}

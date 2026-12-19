package com.jingjia.server.order.fulfillment;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface FulfillmentMapper {

    @Update("UPDATE t_service_order SET state = 'SERVICING', actual_start = #{now}, "
            + "row_version = row_version + 1, updated_at = #{now} "
            + "WHERE id = #{id} AND state = 'READY_FOR_SERVICE' AND row_version = #{version}")
    int start(@Param("id") long id, @Param("version") int version,
              @Param("now") LocalDateTime now);

    @Update("UPDATE t_service_order SET state = 'COMPLETED', actual_finish = #{finish}, "
            + "service_result = #{result}, row_version = row_version + 1, updated_at = #{now} "
            + "WHERE id = #{id} AND state = 'SERVICING' AND row_version = #{version}")
    int complete(@Param("id") long id, @Param("version") int version,
                 @Param("finish") LocalDateTime finish, @Param("result") String result,
                 @Param("now") LocalDateTime now);
}

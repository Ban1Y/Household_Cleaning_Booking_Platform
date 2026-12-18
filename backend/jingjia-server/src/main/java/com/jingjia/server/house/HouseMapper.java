package com.jingjia.server.house;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface HouseMapper {

    String COLUMNS = "id, employer_id, label, layout, area_sqm, address, row_version, created_at, updated_at";

    @Select("SELECT " + COLUMNS + " FROM t_house WHERE employer_id = #{employerId} "
            + "ORDER BY id ASC LIMIT #{limit} OFFSET #{offset}")
    List<HouseEntity> listByEmployer(@Param("employerId") long employerId,
                                     @Param("limit") int limit,
                                     @Param("offset") int offset);

    @Select("SELECT COUNT(*) FROM t_house WHERE employer_id = #{employerId}")
    long countByEmployer(@Param("employerId") long employerId);

    @Select("SELECT " + COLUMNS + " FROM t_house WHERE id = #{id} AND employer_id = #{employerId}")
    HouseEntity findOwned(@Param("id") long id, @Param("employerId") long employerId);

    @Select("SELECT " + COLUMNS + " FROM t_house WHERE id = #{id} AND employer_id = #{employerId} FOR UPDATE")
    HouseEntity lockOwned(@Param("id") long id, @Param("employerId") long employerId);

    @Insert("INSERT INTO t_house (employer_id, label, layout, area_sqm, address, row_version, created_at, updated_at) "
            + "VALUES (#{employerId}, #{label}, #{layout}, #{areaSqm}, #{address}, #{rowVersion}, #{createdAt}, #{updatedAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(HouseEntity entity);

    @Update("UPDATE t_house SET label = #{house.label}, layout = #{house.layout}, "
            + "area_sqm = #{house.areaSqm}, address = #{house.address}, "
            + "row_version = row_version + 1, updated_at = #{house.updatedAt} "
            + "WHERE id = #{house.id} AND employer_id = #{house.employerId} "
            + "AND row_version = #{expectedVersion}")
    int updateOwned(@Param("house") HouseEntity house, @Param("expectedVersion") long expectedVersion);
}

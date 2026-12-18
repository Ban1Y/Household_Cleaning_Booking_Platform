package com.jingjia.server.catalog.admin;

import com.jingjia.server.catalog.ServiceItemRow;
import com.jingjia.server.catalog.ServiceItemTierRow;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface AdminCatalogMapper {

    String COLUMNS = "id, code, name, description, pricing_mode, currency, enabled, version, created_at, updated_at";

    @Select("SELECT " + COLUMNS + " FROM t_service_item WHERE id = #{id}")
    ServiceItemRow findById(@Param("id") long id);

    @Select("SELECT " + COLUMNS + " FROM t_service_item WHERE id = #{id} FOR UPDATE")
    ServiceItemRow lockById(@Param("id") long id);

    @Insert("INSERT INTO t_service_item (code, name, description, pricing_mode, currency, enabled, version, created_at, updated_at) "
            + "VALUES (#{code}, #{name}, #{description,jdbcType=VARCHAR}, #{pricingMode}, #{currency}, #{enabled}, #{version}, #{createdAt}, #{updatedAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertItem(ServiceItemRow row);

    @Update("UPDATE t_service_item SET name = #{name}, description = #{description,jdbcType=VARCHAR}, "
            + "pricing_mode = #{pricingMode}, enabled = #{enabled}, version = version + 1, updated_at = #{updatedAt} "
            + "WHERE id = #{id} AND version = #{version}")
    int updateItem(ServiceItemRow row);

    @Select("<script>SELECT " + COLUMNS + " FROM t_service_item "
            + "<where><if test='enabled != null'>enabled = #{enabled}</if></where> "
            + "ORDER BY id ASC LIMIT #{limit} OFFSET #{offset}</script>")
    List<ServiceItemRow> list(@Param("enabled") Boolean enabled,
                              @Param("limit") int limit,
                              @Param("offset") int offset);

    @Select("<script>SELECT COUNT(*) FROM t_service_item "
            + "<where><if test='enabled != null'>enabled = #{enabled}</if></where></script>")
    long count(@Param("enabled") Boolean enabled);

    @Select("SELECT id, item_id, tier_no, min_area_sqm, max_area_sqm, price, duration_minutes, created_at, updated_at "
            + "FROM t_service_item_tier WHERE item_id = #{itemId} ORDER BY tier_no ASC")
    List<ServiceItemTierRow> listTiersByItemId(@Param("itemId") long itemId);

    @Delete("DELETE FROM t_service_item_tier WHERE item_id = #{itemId}")
    int deleteTiersByItemId(@Param("itemId") long itemId);

    @Insert("INSERT INTO t_service_item_tier (item_id, tier_no, min_area_sqm, max_area_sqm, price, duration_minutes, created_at, updated_at) "
            + "VALUES (#{itemId}, #{tierNo}, #{minAreaSqm}, #{maxAreaSqm,jdbcType=DECIMAL}, #{price}, #{durationMinutes}, #{createdAt}, #{updatedAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertTier(ServiceItemTierRow row);
}

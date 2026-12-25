package com.jingjia.server.catalog;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ServiceItemMapper {

    String COLUMNS = "id, code, name, description, pricing_mode, currency, enabled, version, created_at, updated_at";

    @Select("SELECT " + COLUMNS + " FROM t_service_item WHERE enabled = 1 "
            + "ORDER BY id ASC LIMIT #{limit} OFFSET #{offset}")
    List<ServiceItemRow> listEnabled(@Param("limit") int limit, @Param("offset") int offset);

    @Select("SELECT " + COLUMNS + " FROM t_service_item WHERE id = #{id} AND enabled = 1")
    ServiceItemRow findEnabled(@Param("id") long id);

    @Select("<script>SELECT " + COLUMNS + " FROM t_service_item WHERE enabled = 1 AND id IN "
            + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "ORDER BY id ASC</script>")
    List<ServiceItemRow> findEnabledByIds(@Param("ids") List<Long> ids);

    @Select("SELECT COUNT(*) FROM t_service_item WHERE enabled = 1")
    long countEnabled();

    @Select("<script>SELECT id, item_id, tier_no, min_area_sqm, max_area_sqm, price, duration_minutes, "
            + "created_at, updated_at FROM t_service_item_tier WHERE item_id IN "
            + "<foreach collection='itemIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "ORDER BY item_id ASC, tier_no ASC</script>")
    List<ServiceItemTierRow> listTiersByItemIds(@Param("itemIds") List<Long> itemIds);
}

package com.jingjia.server.house;

import com.jingjia.server.catalog.AreaFormat;
import com.jingjia.server.web.UtcTimes;

public record HouseView(
        String houseId,
        String label,
        String layout,
        String areaSqm,
        String address,
        String rowVersion,
        String createdAt,
        String updatedAt) {

    public static HouseView from(HouseEntity e) {
        return new HouseView(
                String.valueOf(e.getId()),
                e.getLabel(),
                e.getLayout(),
                AreaFormat.format(e.getAreaSqm()),
                e.getAddress(),
                String.valueOf(e.getRowVersion()),
                UtcTimes.format(e.getCreatedAt()),
                UtcTimes.format(e.getUpdatedAt()));
    }
}

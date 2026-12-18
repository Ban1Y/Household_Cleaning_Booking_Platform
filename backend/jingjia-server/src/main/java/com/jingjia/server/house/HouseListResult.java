package com.jingjia.server.house;

import java.util.List;

public record HouseListResult(List<HouseView> items, int page, int pageSize, long total) {
}

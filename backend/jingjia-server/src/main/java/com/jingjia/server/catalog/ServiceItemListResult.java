package com.jingjia.server.catalog;

import java.util.List;

public record ServiceItemListResult(List<ServiceItemView> items, int page, int pageSize, long total) {
}

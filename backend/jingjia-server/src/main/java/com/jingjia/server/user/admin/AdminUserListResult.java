package com.jingjia.server.user.admin;

import java.util.List;

public record AdminUserListResult(
        List<AdminUserView> items,
        int page,
        int pageSize,
        long total) {
}

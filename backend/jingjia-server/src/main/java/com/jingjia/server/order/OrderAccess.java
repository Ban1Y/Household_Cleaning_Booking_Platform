package com.jingjia.server.order;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.identity.Role;
import com.jingjia.server.user.UserEntity;
import com.jingjia.server.user.UserMapper;

/** 订单接口的角色门禁与归属可见性判断。 */
public final class OrderAccess {

    private OrderAccess() {
    }

    /** 仅客户端角色（雇主/阿姨）可访问，运营账号走后台接口。 */
    public static Role requireClientRole(long actorId, UserMapper users) {
        UserEntity user = users.findById(actorId);
        if (user == null || !user.isEnabled()) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        if (user.getRole() != Role.EMPLOYER && user.getRole() != Role.CLEANER) {
            throw ApiException.of(ErrorCode.FORBIDDEN);
        }
        return user.getRole();
    }

    public static Role requireRole(long actorId, UserMapper users, Role required) {
        UserEntity user = users.findById(actorId);
        if (user == null || !user.isEnabled()) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        if (required != null && user.getRole() != required) {
            throw ApiException.of(ErrorCode.FORBIDDEN);
        }
        if (user.getRole() != Role.EMPLOYER && user.getRole() != Role.CLEANER) {
            throw ApiException.of(ErrorCode.FORBIDDEN);
        }
        return user.getRole();
    }

    public static boolean visible(OrderRow row, long actorId, Role role) {
        if (row == null) {
            return false;
        }
        if (role == Role.EMPLOYER) {
            return row.getEmployerId() == actorId;
        }
        if (role == Role.CLEANER) {
            return row.getCleanerId() == actorId;
        }
        return false;
    }

    public static void requireVisible(OrderRow row, long actorId, Role role) {
        if (!visible(row, actorId, role)) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
    }
}

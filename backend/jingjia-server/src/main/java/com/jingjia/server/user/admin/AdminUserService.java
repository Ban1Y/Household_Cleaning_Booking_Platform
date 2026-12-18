package com.jingjia.server.user.admin;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.web.InputValues;
import com.jingjia.server.web.ListInputs;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.Set;

@Service
public class AdminUserService {

    private static final Set<String> UPDATE_FIELDS = Set.of(
            "expectedVersion", "role", "enabled", "cleanerName");
    private static final Set<String> LIST_ROLES = Set.of("EMPLOYER", "CLEANER", "ADMIN");

    private final AdminUserMapper users;
    private final AdminAccess admin;
    private final CommandExecutor commands;

    public AdminUserService(AdminUserMapper users, AdminAccess admin, CommandExecutor commands) {
        this.users = users;
        this.admin = admin;
        this.commands = commands;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminUserListResult list(long actor, MultiValueMap<String, String> query) {
        admin.require(actor);
        MultiValueMap<String, String> paging = new LinkedMultiValueMap<>(query);
        String keyword = filter(paging, "keyword");
        String role = filter(paging, "role");
        if (keyword.length() > 64) {
            throw ApiException.invalid(FieldErrors.outOfRange("/keyword", "最多64字符"));
        }
        if (!role.isEmpty() && !LIST_ROLES.contains(role)) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/role", "未知角色"));
        }
        ListInputs page = ListInputs.parse(paging);
        return new AdminUserListResult(
                users.list(keyword, role.isEmpty() ? null : role, page.enabled(), page.pageSize(), page.offset())
                        .stream()
                        .map(AdminUserService::view)
                        .toList(),
                page.page(),
                page.pageSize(),
                users.count(keyword, role.isEmpty() ? null : role, page.enabled()));
    }

    public CommandResult update(long actor, String pathId, JsonNode body, String key, String requestId) {
        admin.require(actor);
        long userId = InputValues.id(pathId, "userId");
        InputValues.object(body, UPDATE_FIELDS);
        int expectedVersion = InputValues.version(body, "expectedVersion");
        Role role = parseRole(body);
        boolean enabled = InputValues.bool(body, "enabled");
        boolean hasCleanerName = body.has("cleanerName");
        String cleanerName = hasCleanerName ? InputValues.boundedText(body, "cleanerName", 64) : null;
        UpdateInput input = new UpdateInput(expectedVersion, role, enabled, hasCleanerName, cleanerName);

        requireManaged(users.find(userId));
        return commands.execute(
                CommandSpec.of("updateAdminUser", "PATCH", "/api/v1/admin/users/" + userId),
                key,
                body,
                requestId,
                () -> applyUpdate(actor, userId, input, requestId),
                this::isVisible);
    }

    private CommandOutcome<AdminUserView> applyUpdate(long actor, long userId, UpdateInput input,
                                                      String requestId) {
        admin.require(actor);
        // 规格 §6.11.2 锁顺序：先锁 t_cleaner（若存在）→ 再锁 t_user
        CleanerStateRow cleaner = users.lockCleaner(userId);
        AdminUserRow current = requireManaged(users.lockUser(userId));
        if (current.getAdminVersion() == null || current.getAdminVersion() != input.expectedVersion()) {
            throw ApiException.of(ErrorCode.RESOURCE_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch("/expectedVersion", "用户版本不一致"));
        }

        boolean roleChanged = current.getRole() != input.role();
        boolean enabledChanged = current.isEnabled() != input.enabled();
        boolean insertCleaner = input.role() == Role.CLEANER && cleaner == null;
        if (insertCleaner && (!input.hasCleanerName() || input.cleanerName() == null)) {
            throw ApiException.invalid(FieldErrors.required(
                    "/cleanerName", "首次转为阿姨时必须填写对外显示名"));
        }
        boolean nameChanged = cleaner != null && input.hasCleanerName()
                && !input.cleanerName().equals(cleaner.getDisplayName());
        boolean desiredCleanerEnabled = input.role() == Role.CLEANER && input.enabled();
        boolean cleanerEnabledChanged = cleaner != null && cleaner.isEnabled() != desiredCleanerEnabled;
        boolean actualChange = roleChanged || enabledChanged || insertCleaner
                || nameChanged || cleanerEnabledChanged;
        if (!actualChange) {
            return CommandOutcome.ok(view(users.find(userId)), String.valueOf(userId));
        }

        if ((roleChanged || !input.enabled()) && users.countUnclosedOrders(userId) > 0) {
            throw ApiException.of(ErrorCode.ORDER_STATE_CONFLICT,
                    "账号还有未结案工单，结案后才能调整角色或停用。");
        }

        LocalDateTime now = UtcTimes.nowUtc();
        if (insertCleaner) {
            users.insertCleaner(userId, input.cleanerName(), input.enabled(), now);
        } else if (cleaner != null && (nameChanged || cleanerEnabledChanged)) {
            String newName = nameChanged ? input.cleanerName() : cleaner.getDisplayName();
            users.updateCleaner(userId, newName, desiredCleanerEnabled, now);
        }
        int affected = users.updateUser(userId, input.role(), input.enabled(), input.expectedVersion(), now);
        if (affected != 1) {
            throw new IllegalStateException("用户更新影响行数异常");
        }
        users.insertAudit(actor, userId, current.getRole(), input.role(),
                current.isEnabled(), input.enabled(), requestId, now);
        return CommandOutcome.ok(view(users.find(userId)), String.valueOf(userId));
    }

    private static Role parseRole(JsonNode body) {
        JsonNode node = body.get("role");
        if (node == null) {
            throw ApiException.invalid(FieldErrors.required("/role"));
        }
        if (node.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/role"));
        }
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType("/role", "必须为字符串"));
        }
        String raw = node.stringValue();
        if (!"EMPLOYER".equals(raw) && !"CLEANER".equals(raw)) {
            throw ApiException.invalid(FieldErrors.notAllowed("/role", "仅可调整雇主和阿姨角色"));
        }
        return Role.valueOf(raw);
    }

    private static AdminUserRow requireManaged(AdminUserRow user) {
        if (user == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        if (user.getRole() == Role.ADMIN) {
            throw ApiException.of(ErrorCode.FORBIDDEN, "管理员账号不可在这里调整");
        }
        return user;
    }

    private static String filter(MultiValueMap<String, String> query, String name) {
        var values = query.remove(name);
        if (values == null) {
            return "";
        }
        if (values.size() != 1) {
            throw ApiException.invalid(FieldErrors.notAllowed("/" + name, "参数不可重复"));
        }
        String value = values.getFirst();
        return value == null ? "" : value.strip();
    }

    private static AdminUserView view(AdminUserRow row) {
        if (row == null) {
            throw new IllegalStateException("用户视图缺少数据行");
        }
        boolean cleaner = row.getRole() == Role.CLEANER;
        return new AdminUserView(
                String.valueOf(row.getUserId()),
                row.getLoginName(),
                row.getRole().name(),
                row.isEnabled(),
                String.valueOf(row.getAdminVersion()),
                cleaner ? row.getCleanerName() : null,
                cleaner ? row.getQualificationStatus() : null,
                cleaner && row.getHealthCertValidUntil() != null
                        ? row.getHealthCertValidUntil().toString() : null,
                UtcTimes.format(row.getCreatedAt()),
                UtcTimes.format(row.getUpdatedAt()));
    }

    private boolean isVisible(long actor, String resource) {
        admin.require(actor);
        if (resource == null) {
            return false;
        }
        try {
            return users.find(Long.parseLong(resource)) != null;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private record UpdateInput(int expectedVersion, Role role, boolean enabled,
                               boolean hasCleanerName, String cleanerName) {
    }
}

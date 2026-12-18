package com.jingjia.server.catalog;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.user.UserEntity;
import com.jingjia.server.user.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.util.MultiValueMap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 公共保洁项目目录只读路径（规格 §6.3.1）：任意已登录角色可读，仅返回启用项目。
 */
@Service
public class ServiceCatalogService {

    private static final Set<String> ALLOWED_PARAMS = Set.of("page", "pageSize");

    private final ServiceItemMapper serviceItemMapper;
    private final UserMapper userMapper;

    public ServiceCatalogService(ServiceItemMapper serviceItemMapper, UserMapper userMapper) {
        this.serviceItemMapper = serviceItemMapper;
        this.userMapper = userMapper;
    }

    public ServiceItemListResult list(long actorId, MultiValueMap<String, String> query) {
        UserEntity user = userMapper.findById(actorId);
        if (user == null || !user.isEnabled()) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        Role role = user.getRole();
        if (role != Role.EMPLOYER && role != Role.CLEANER && role != Role.ADMIN) {
            throw ApiException.of(ErrorCode.FORBIDDEN);
        }
        assertAllowedQueryParams(query);
        int page = parsePaging(query.getFirst("page"), "page", 1, 1, 10000);
        int pageSize = parsePaging(query.getFirst("pageSize"), "pageSize", 20, 1, 100);
        int offset = (page - 1) * pageSize;

        List<ServiceItemRow> rows = serviceItemMapper.listEnabled(pageSize, offset);
        long total = serviceItemMapper.countEnabled();
        List<ServiceItemView> items = toViews(rows);
        return new ServiceItemListResult(items, page, pageSize, total);
    }

    private List<ServiceItemView> toViews(List<ServiceItemRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(ServiceItemRow::getId).toList();
        Map<Long, List<ServiceItemTierRow>> tiersByItem = new HashMap<>();
        for (ServiceItemTierRow tier : serviceItemMapper.listTiersByItemIds(ids)) {
            tiersByItem.computeIfAbsent(tier.getItemId(), k -> new ArrayList<>()).add(tier);
        }
        return rows.stream()
                .map(row -> ServiceItemViews.from(row, tiersByItem.getOrDefault(row.getId(), List.of())))
                .toList();
    }

    private static void assertAllowedQueryParams(MultiValueMap<String, String> query) {
        for (var entry : query.entrySet()) {
            String name = entry.getKey();
            if (!ALLOWED_PARAMS.contains(name) || entry.getValue().size() != 1) {
                throw ApiException.invalid(FieldErrors.notAllowed(
                        "/" + name, "本接口不接受该筛选字段或重复参数"));
            }
        }
    }

    private static int parsePaging(String raw, String name, int defaultValue, int min, int max) {
        if (raw == null || raw.isEmpty()) {
            return defaultValue;
        }
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/" + name, "必须为整数"));
        }
        if (value < min || value > max) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/" + name, "必须为 " + min + " 至 " + max + " 的整数"));
        }
        return value;
    }
}

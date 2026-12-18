package com.jingjia.server.catalog.admin;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.catalog.AreaFormat;
import com.jingjia.server.catalog.PricingMode;
import com.jingjia.server.catalog.ServiceItemListResult;
import com.jingjia.server.catalog.ServiceItemMapper;
import com.jingjia.server.catalog.ServiceItemRow;
import com.jingjia.server.catalog.ServiceItemTierRow;
import com.jingjia.server.catalog.ServiceItemView;
import com.jingjia.server.catalog.ServiceItemViews;
import com.jingjia.server.catalog.ServiceTier;
import com.jingjia.server.catalog.TierRules;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.web.InputValues;
import com.jingjia.server.web.ListInputs;
import com.jingjia.server.web.UtcTimes;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 运营保洁项目目录管理（规格 §6.3.2–§6.3.4）。写命令走幂等执行器，
 * 创建/修改都按阶梯规则（T2.2）整体校验，时间由应用层写 UTC。
 */
@Service
public class AdminCatalogService {

    private static final Set<String> CREATE_FIELDS = Set.of(
            "code", "name", "description", "pricingMode", "enabled", "tiers");
    private static final Set<String> UPDATE_FIELDS = Set.of(
            "expectedCatalogVersion", "name", "description", "pricingMode", "enabled", "tiers");
    private static final Set<String> TIER_FIELDS = Set.of(
            "minAreaSqm", "maxAreaSqm", "price", "durationMinutes");

    private static final String AREA_PATTERN = "^[0-9]{1,5}(\\.[0-9]{1,2})?$";
    private static final String MONEY_PATTERN = "^(0|[1-9][0-9]{0,4})\\.[0-9]{2}$";
    private static final String CODE_PATTERN = "^[A-Z][A-Z0-9_]{1,31}$";

    private final AdminCatalogMapper mapper;
    private final ServiceItemMapper serviceItemMapper;
    private final AdminAccess access;
    private final CommandExecutor commands;

    public AdminCatalogService(AdminCatalogMapper mapper,
                               ServiceItemMapper serviceItemMapper,
                               AdminAccess access,
                               CommandExecutor commands) {
        this.mapper = mapper;
        this.serviceItemMapper = serviceItemMapper;
        this.access = access;
        this.commands = commands;
    }

    // ------------------------------------------------------------------ 列表

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ServiceItemListResult list(long actor, MultiValueMap<String, String> query) {
        access.require(actor);
        ListInputs q = ListInputs.parse(query);
        List<ServiceItemRow> rows = mapper.list(q.enabled(), q.pageSize(), q.offset());
        long total = mapper.count(q.enabled());
        List<ServiceItemView> items = toViews(rows);
        return new ServiceItemListResult(items, q.page(), q.pageSize(), total);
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

    // ------------------------------------------------------------------ 创建 / 修改

    public CommandResult write(long actor, String rawId, JsonNode body, String key, String requestId) {
        access.require(actor);
        boolean create = rawId == null;
        if (create) {
            return create(actor, body, key, requestId);
        }
        long id = InputValues.id(rawId, "serviceItemId");
        return update(actor, id, body, key, requestId);
    }

    private CommandResult create(long actor, JsonNode body, String key, String requestId) {
        InputValues.object(body, CREATE_FIELDS);
        String code = InputValues.text(body, "code");
        if (!code.matches(CODE_PATTERN)) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/code", "目录编码格式不合法"));
        }
        String name = InputValues.boundedText(body, "name", 64);
        String description = body.has("description") ? parseDescription(body.get("description")) : null;
        PricingMode pricingMode = parsePricingMode(requireNode(body, "pricingMode"));
        boolean enabled = !body.has("enabled") || InputValues.bool(body, "enabled");
        if (!body.has("tiers")) {
            throw ApiException.invalid(FieldErrors.required("/tiers"));
        }
        List<ServiceTier> tiers = parseTiers(body.get("tiers"), pricingMode);
        CreateInput input = new CreateInput(code, name, description, pricingMode, enabled, tiers);

        return commands.execute(
                CommandSpec.of("createServiceItem", "POST", "/api/v1/admin/service-items"),
                key,
                body,
                requestId,
                () -> applyCreate(actor, input),
                this::isVisible);
    }

    private CommandOutcome<ServiceItemView> applyCreate(long actor, CreateInput input) {
        access.require(actor);
        LocalDateTime now = UtcTimes.nowUtc();
        ServiceItemRow row = new ServiceItemRow();
        row.setCode(input.code());
        row.setName(input.name());
        row.setDescription(input.description());
        row.setPricingMode(input.pricingMode());
        row.setCurrency("CNY");
        row.setEnabled(input.enabled());
        row.setVersion(1);
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        try {
            mapper.insertItem(row);
        } catch (DuplicateKeyException e) {
            throw ApiException.invalid(FieldErrors.duplicate("/code", "目录编码已存在"));
        }
        for (ServiceTier tier : input.tiers()) {
            mapper.insertTier(toTierRow(row.getId(), tier, now));
        }
        ServiceItemView view = ServiceItemViews.from(row, mapper.listTiersByItemId(row.getId()));
        return CommandOutcome.created("/api/v1/admin/service-items/" + row.getId(),
                view, String.valueOf(row.getId()));
    }

    private CommandResult update(long actor, long id, JsonNode body, String key, String requestId) {
        InputValues.object(body, UPDATE_FIELDS);
        if (!body.has("expectedCatalogVersion")) {
            throw ApiException.invalid(FieldErrors.required("/expectedCatalogVersion"));
        }
        int expectedVersion = InputValues.version(body, "expectedCatalogVersion");
        boolean hasMutable = body.has("name") || body.has("description")
                || body.has("pricingMode") || body.has("enabled") || body.has("tiers");
        if (!hasMutable) {
            throw ApiException.invalid(FieldErrors.required("/", "至少提供一个可变字段"));
        }
        ServiceItemRow current = mapper.findById(id);
        if (current == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }

        String name = body.has("name") ? InputValues.boundedText(body, "name", 64) : null;
        boolean descriptionPresent = body.has("description");
        String description = descriptionPresent ? parseDescription(body.get("description")) : null;
        PricingMode pricingMode = body.has("pricingMode")
                ? parsePricingMode(body.get("pricingMode")) : null;
        Boolean enabled = body.has("enabled") ? InputValues.bool(body, "enabled") : null;

        PricingMode effectiveMode = pricingMode != null ? pricingMode : current.getPricingMode();
        List<ServiceTier> tiers = null;
        if (body.has("tiers")) {
            tiers = parseTiers(body.get("tiers"), effectiveMode);
        } else if (pricingMode != null) {
            List<ServiceTier> existing = mapper.listTiersByItemId(id).stream()
                    .map(AdminCatalogService::toDomainTier)
                    .toList();
            TierRules.validate(effectiveMode, existing);
        }
        UpdateInput input = new UpdateInput(
                expectedVersion, name, descriptionPresent, description, pricingMode, enabled, tiers);

        return commands.execute(
                CommandSpec.of("updateServiceItem", "PATCH", "/api/v1/admin/service-items/" + id),
                key,
                body,
                requestId,
                () -> applyUpdate(actor, id, input),
                this::isVisible);
    }

    private CommandOutcome<ServiceItemView> applyUpdate(long actor, long id, UpdateInput input) {
        access.require(actor);
        ServiceItemRow row = mapper.lockById(id);
        if (row == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        if (row.getVersion() == null || row.getVersion().intValue() != input.expectedCatalogVersion()) {
            throw ApiException.of(ErrorCode.RESOURCE_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch("/expectedCatalogVersion", "目录版本不一致"));
        }
        if (row.getVersion().intValue() == Integer.MAX_VALUE) {
            throw new IllegalStateException("目录版本已耗尽，需要人工处理");
        }
        if (input.name() != null) {
            row.setName(input.name());
        }
        if (input.descriptionPresent()) {
            row.setDescription(input.description());
        }
        if (input.pricingMode() != null) {
            row.setPricingMode(input.pricingMode());
        }
        if (input.enabled() != null) {
            row.setEnabled(input.enabled());
        }
        LocalDateTime now = UtcTimes.nowUtc();
        row.setUpdatedAt(now);
        if (input.tiers() != null) {
            mapper.deleteTiersByItemId(id);
            for (ServiceTier tier : input.tiers()) {
                mapper.insertTier(toTierRow(id, tier, now));
            }
        }
        int affected = mapper.updateItem(row);
        if (affected != 1) {
            throw new IllegalStateException("目录更新影响行数异常");
        }
        row.setVersion(row.getVersion() + 1);
        ServiceItemView view = ServiceItemViews.from(row, mapper.listTiersByItemId(id));
        return CommandOutcome.ok(view, String.valueOf(id));
    }

    // ------------------------------------------------------------------ 校验与解析

    private static JsonNode requireNode(JsonNode body, String field) {
        JsonNode node = body.get(field);
        if (node == null) {
            throw ApiException.invalid(FieldErrors.required("/" + field));
        }
        if (node.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/" + field));
        }
        return node;
    }

    private static String parseDescription(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType("/description", "必须为字符串或 null"));
        }
        String value = node.stringValue();
        if (value.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid(FieldErrors.invalidFormat("/description", "不得含控制字符"));
        }
        String trimmed = value.strip();
        if (trimmed.codePointCount(0, trimmed.length()) > 500) {
            throw ApiException.invalid(FieldErrors.outOfRange("/description", "长度必须为 0—500"));
        }
        return trimmed;
    }

    private static PricingMode parsePricingMode(JsonNode node) {
        if (node == null) {
            throw ApiException.invalid(FieldErrors.required("/pricingMode"));
        }
        if (node.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/pricingMode"));
        }
        if (!node.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType("/pricingMode", "必须为字符串"));
        }
        String value = node.stringValue();
        if ("AREA_TIER".equals(value)) {
            return PricingMode.AREA_TIER;
        }
        if ("FIXED".equals(value)) {
            return PricingMode.FIXED;
        }
        throw ApiException.invalid(FieldErrors.invalidFormat(
                "/pricingMode", "必须为 AREA_TIER 或 FIXED"));
    }

    private static List<ServiceTier> parseTiers(JsonNode tiersNode, PricingMode mode) {
        if (tiersNode == null) {
            throw ApiException.invalid(FieldErrors.required("/tiers"));
        }
        if (tiersNode.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/tiers"));
        }
        if (!tiersNode.isArray()) {
            throw ApiException.invalid(FieldErrors.invalidType("/tiers", "必须为数组"));
        }
        List<ServiceTier> raw = new ArrayList<>();
        for (int i = 0; i < tiersNode.size(); i++) {
            JsonNode tierNode = tiersNode.get(i);
            String base = "/tiers/" + i;
            if (tierNode == null || !tierNode.isObject()) {
                throw ApiException.invalid(FieldErrors.invalidType(base, "阶梯必须为对象"));
            }
            for (String field : tierNode.propertyNames()) {
                if (!TIER_FIELDS.contains(field)) {
                    throw ApiException.invalid(FieldErrors.unknownField(
                            base + "/" + field, "不接受的字段"));
                }
            }
            BigDecimal minAreaSqm = parseRequiredArea(tierNode, "minAreaSqm", base);
            BigDecimal maxAreaSqm = parseNullableArea(tierNode, "maxAreaSqm", base);
            BigDecimal price = parsePrice(tierNode, base);
            int durationMinutes = parseDuration(tierNode, base);
            raw.add(new ServiceTier(i + 1, minAreaSqm, maxAreaSqm, price, durationMinutes));
        }
        return TierRules.validate(mode, raw);
    }

    private static BigDecimal parseRequiredArea(JsonNode tierNode, String field, String base) {
        if (!tierNode.has(field)) {
            throw ApiException.invalid(FieldErrors.required(base + "/" + field));
        }
        JsonNode value = tierNode.get(field);
        if (value.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed(base + "/" + field));
        }
        return parseAreaString(value, base + "/" + field);
    }

    private static BigDecimal parseNullableArea(JsonNode tierNode, String field, String base) {
        if (!tierNode.has(field)) {
            throw ApiException.invalid(FieldErrors.required(base + "/" + field));
        }
        JsonNode value = tierNode.get(field);
        if (value.isNull()) {
            return null;
        }
        return parseAreaString(value, base + "/" + field);
    }

    private static BigDecimal parseAreaString(JsonNode value, String pointer) {
        if (!value.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType(pointer, "面积必须为字符串"));
        }
        String trimmed = value.stringValue().strip();
        if (!trimmed.matches(AREA_PATTERN)) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    pointer, "面积必须为最多两位小数的数字字符串"));
        }
        return new BigDecimal(trimmed).setScale(2, RoundingMode.UNNECESSARY);
    }

    private static BigDecimal parsePrice(JsonNode tierNode, String base) {
        String pointer = base + "/price";
        if (!tierNode.has("price")) {
            throw ApiException.invalid(FieldErrors.required(pointer));
        }
        JsonNode value = tierNode.get("price");
        if (value.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed(pointer));
        }
        if (!value.isString()) {
            throw ApiException.invalid(FieldErrors.invalidType(pointer, "金额必须为字符串"));
        }
        String text = value.stringValue();
        if (!text.matches(MONEY_PATTERN)) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    pointer, "必须为 0.00—99999.99 的两位小数字符串"));
        }
        return new BigDecimal(text);
    }

    private static int parseDuration(JsonNode tierNode, String base) {
        String pointer = base + "/durationMinutes";
        if (!tierNode.has("durationMinutes")) {
            throw ApiException.invalid(FieldErrors.required(pointer));
        }
        JsonNode value = tierNode.get("durationMinutes");
        if (value.isNull()) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed(pointer));
        }
        if (!value.isIntegralNumber()) {
            throw ApiException.invalid(FieldErrors.invalidType(pointer, "必须为整数"));
        }
        if (!value.canConvertToInt() || value.intValue() < 1 || value.intValue() > 1440) {
            throw ApiException.invalid(FieldErrors.outOfRange(pointer, "工时必须在 1—1440 之间"));
        }
        return value.intValue();
    }

    // ------------------------------------------------------------------ 工具

    private static ServiceItemTierRow toTierRow(long itemId, ServiceTier tier, LocalDateTime now) {
        ServiceItemTierRow row = new ServiceItemTierRow();
        row.setItemId(itemId);
        row.setTierNo(tier.tierNo());
        row.setMinAreaSqm(AreaFormat.normalize(tier.minAreaSqm()));
        row.setMaxAreaSqm(tier.maxAreaSqm() == null ? null : AreaFormat.normalize(tier.maxAreaSqm()));
        row.setPrice(tier.price());
        row.setDurationMinutes(tier.durationMinutes());
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        return row;
    }

    private static ServiceTier toDomainTier(ServiceItemTierRow row) {
        return new ServiceTier(row.getTierNo(), row.getMinAreaSqm(), row.getMaxAreaSqm(),
                row.getPrice(), row.getDurationMinutes());
    }

    private boolean isVisible(long actor, String resource) {
        access.require(actor);
        if (resource == null) {
            return false;
        }
        try {
            return mapper.findById(Long.parseLong(resource)) != null;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private record CreateInput(String code, String name, String description, PricingMode pricingMode,
                               boolean enabled, List<ServiceTier> tiers) {
    }

    private record UpdateInput(int expectedCatalogVersion, String name, boolean descriptionPresent,
                               String description, PricingMode pricingMode, Boolean enabled,
                               List<ServiceTier> tiers) {
    }
}

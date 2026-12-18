package com.jingjia.server.house;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.catalog.AreaFormat;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.user.UserEntity;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import org.springframework.util.MultiValueMap;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 房屋业务（规格 §4.1 / §6.2）。所有写操作经 {@link CommandExecutor} 幂等执行，
 * 写事务内先 {@code SELECT ... FOR UPDATE} 锁房屋行，再比对版本。
 */
@Service
public class HouseService {

    private static final Set<String> ALLOWED_LIST_PARAMS = Set.of("page", "pageSize");
    private static final BigDecimal MIN_AREA = new BigDecimal("10.00");
    private static final BigDecimal MAX_AREA = new BigDecimal("1000.00");
    private static final String AREA_PATTERN = "^[0-9]{1,4}(\\.[0-9]{1,2})?$";
    private static final String VERSION_PATTERN = "^[1-9][0-9]{0,9}$";

    private final HouseMapper houseMapper;
    private final CommandExecutor commandExecutor;
    private final UserMapper userMapper;

    public HouseService(HouseMapper houseMapper,
                        CommandExecutor commandExecutor,
                        UserMapper userMapper) {
        this.houseMapper = houseMapper;
        this.commandExecutor = commandExecutor;
        this.userMapper = userMapper;
    }

    // ------------------------------------------------------------------ 列表

    public HouseListResult list(long actorId, MultiValueMap<String, String> query) {
        assertEmployerRole(actorId);
        assertAllowedQueryParams(query);
        int page = parsePaging(query.getFirst("page"), "page", 1, 1, 10000);
        int pageSize = parsePaging(query.getFirst("pageSize"), "pageSize", 20, 1, 100);
        int offset = (page - 1) * pageSize;
        List<HouseView> items = houseMapper.listByEmployer(actorId, pageSize, offset).stream()
                .map(HouseView::from)
                .toList();
        long total = houseMapper.countByEmployer(actorId);
        return new HouseListResult(items, page, pageSize, total);
    }

    // ------------------------------------------------------------------ 创建

    public CommandResult create(long actorId, HouseCreateRequest body, String key, String requestId) {
        assertEmployerRole(actorId);
        HouseInput input = validateCreate(body);
        return commandExecutor.execute(
                CommandSpec.of("createHouse", "POST", "/api/v1/houses"),
                key,
                body,
                requestId,
                () -> applyCreate(actorId, input),
                this::isOwnedBy);
    }

    private HouseInput validateCreate(HouseCreateRequest body) {
        requirePresent(body::has, body::hasWrongType, "label");
        requirePresent(body::has, body::hasWrongType, "layout");
        requirePresent(body::has, body::hasWrongType, "areaSqm");
        requirePresent(body::has, body::hasWrongType, "address");

        String label = validateText(body.getLabel(), "/label", 32);
        String layout = validateText(body.getLayout(), "/layout", 32);
        BigDecimal areaSqm = parseArea(body.getAreaSqm(), "/areaSqm");
        String address = validateText(body.getAddress(), "/address", 500);
        return new HouseInput(label, layout, areaSqm, address);
    }

    private CommandOutcome<HouseView> applyCreate(long actorId, HouseInput input) {
        HouseEntity entity = new HouseEntity();
        entity.setEmployerId(actorId);
        entity.setLabel(input.label());
        entity.setLayout(input.layout());
        entity.setAreaSqm(AreaFormat.normalize(input.areaSqm()));
        entity.setAddress(input.address());
        entity.setRowVersion(1);
        LocalDateTime now = UtcTimes.nowUtc();
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        houseMapper.insert(entity);

        HouseEntity stored = houseMapper.findOwned(entity.getId(), actorId);
        if (stored == null) {
            throw new IllegalStateException("房屋创建后未找到记录");
        }
        return CommandOutcome.created("/api/v1/houses/" + entity.getId(),
                HouseView.from(stored), String.valueOf(entity.getId()));
    }

    // ------------------------------------------------------------------ 修改

    public CommandResult update(long actorId, String rawHouseId, HouseUpdateRequest body,
                                String key, String requestId) {
        assertEmployerRole(actorId);
        HouseUpdateInput input = validateUpdate(body);
        long houseId = parseHouseId(rawHouseId);
        if (houseMapper.findOwned(houseId, actorId) == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return commandExecutor.execute(
                CommandSpec.of("updateHouse", "PATCH", "/api/v1/houses/" + houseId),
                key,
                body,
                requestId,
                () -> applyUpdate(actorId, houseId, input),
                this::isOwnedBy);
    }

    private HouseUpdateInput validateUpdate(HouseUpdateRequest body) {
        if (!body.has("expectedRowVersion")) {
            throw ApiException.invalid(FieldErrors.required("/expectedRowVersion"));
        }
        if (body.hasWrongType("expectedRowVersion")) {
            throw ApiException.invalid(FieldErrors.invalidType(
                    "/expectedRowVersion", "期望版本必须是字符串形态的十进制整数，不接受 JSON 数值"));
        }
        if (body.getExpectedRowVersion() == null) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed("/expectedRowVersion"));
        }
        if (!body.getExpectedRowVersion().matches(VERSION_PATTERN)) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/expectedRowVersion", "必须为无前导零的十进制正整数，最多10位"));
        }
        int expectedRowVersion;
        try {
            expectedRowVersion = Integer.parseInt(body.getExpectedRowVersion());
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/expectedRowVersion", "版本超出范围"));
        }

        boolean hasMutable = body.has("label") || body.has("layout")
                || body.has("areaSqm") || body.has("address");
        if (!hasMutable) {
            throw ApiException.invalid(FieldErrors.required("/", "至少提供一个可修改字段"));
        }

        String label = null;
        if (body.has("label")) {
            requirePresent(body::has, body::hasWrongType, "label");
            label = validateText(body.getLabel(), "/label", 32);
        }
        String layout = null;
        if (body.has("layout")) {
            requirePresent(body::has, body::hasWrongType, "layout");
            layout = validateText(body.getLayout(), "/layout", 32);
        }
        BigDecimal areaSqm = null;
        if (body.has("areaSqm")) {
            requirePresent(body::has, body::hasWrongType, "areaSqm");
            areaSqm = parseArea(body.getAreaSqm(), "/areaSqm");
        }
        String address = null;
        if (body.has("address")) {
            requirePresent(body::has, body::hasWrongType, "address");
            address = validateText(body.getAddress(), "/address", 500);
        }
        return new HouseUpdateInput(expectedRowVersion, label, layout, areaSqm, address);
    }

    private CommandOutcome<HouseView> applyUpdate(long actorId, long houseId, HouseUpdateInput input) {
        HouseEntity current = houseMapper.lockOwned(houseId, actorId);
        if (current == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        if (current.getRowVersion().intValue() != input.expectedRowVersion()) {
            throw ApiException.of(ErrorCode.RESOURCE_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch(
                            "/expectedRowVersion", "期望版本与当前版本不一致"));
        }
        if (input.label() != null) {
            current.setLabel(input.label());
        }
        if (input.layout() != null) {
            current.setLayout(input.layout());
        }
        if (input.areaSqm() != null) {
            current.setAreaSqm(AreaFormat.normalize(input.areaSqm()));
        }
        if (input.address() != null) {
            current.setAddress(input.address());
        }
        current.setUpdatedAt(UtcTimes.nowUtc());

        int affected = houseMapper.updateOwned(current, input.expectedRowVersion());
        if (affected != 1) {
            throw new IllegalStateException("房屋更新影响行数异常");
        }
        HouseEntity updated = houseMapper.findOwned(houseId, actorId);
        if (updated == null) {
            throw new IllegalStateException("房屋更新后未找到记录");
        }
        return CommandOutcome.ok(HouseView.from(updated), String.valueOf(houseId));
    }

    // ------------------------------------------------------------------ 工具

    private boolean isOwnedBy(long actorId, String resourceId) {
        if (resourceId == null) {
            return false;
        }
        try {
            return houseMapper.findOwned(Long.parseLong(resourceId), actorId) != null;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static long parseHouseId(String raw) {
        if (raw == null || !raw.matches("^[1-9][0-9]{0,18}$")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/houseId", "必须为无前导零的十进制正整数"));
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/houseId", "超出支持的整数范围"));
        }
    }

    private static void requirePresent(java.util.function.Predicate<String> has,
                                       java.util.function.Predicate<String> wrongType,
                                       String field) {
        String path = "/" + field;
        if (!has.test(field)) {
            throw ApiException.invalid(FieldErrors.required(path));
        }
        if (wrongType.test(field)) {
            throw ApiException.invalid(FieldErrors.invalidType(path, "必须为字符串"));
        }
    }

    private static String validateText(String raw, String path, int max) {
        if (raw == null) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed(path));
        }
        if (raw.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid(FieldErrors.invalidFormat(path, "不得含控制字符"));
        }
        String trimmed = raw.strip();
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length < 1 || length > max) {
            throw ApiException.invalid(FieldErrors.outOfRange(path, "长度必须为 1—" + max));
        }
        return trimmed;
    }

    private static BigDecimal parseArea(String raw, String path) {
        if (raw == null) {
            throw ApiException.invalid(FieldErrors.nullNotAllowed(path));
        }
        String trimmed = raw.strip();
        if (!trimmed.matches(AREA_PATTERN)) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    path, "面积必须为最多两位小数的数字字符串"));
        }
        BigDecimal area = new BigDecimal(trimmed).setScale(2, RoundingMode.UNNECESSARY);
        if (area.compareTo(MIN_AREA) < 0 || area.compareTo(MAX_AREA) > 0) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    path, "面积必须在 10.00 至 1000.00 之间"));
        }
        return area;
    }

    private static void assertAllowedQueryParams(MultiValueMap<String, String> query) {
        for (var entry : query.entrySet()) {
            String name = entry.getKey();
            if (!ALLOWED_LIST_PARAMS.contains(name) || entry.getValue().size() != 1) {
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

    private void assertEmployerRole(long actorId) {
        UserEntity user = userMapper.findById(actorId);
        if (user == null || !user.isEnabled()) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        if (user.getRole() != Role.EMPLOYER) {
            throw ApiException.of(ErrorCode.FORBIDDEN);
        }
    }

    private record HouseInput(String label, String layout, BigDecimal areaSqm, String address) {
    }

    private record HouseUpdateInput(int expectedRowVersion, String label, String layout,
                                    BigDecimal areaSqm, String address) {
    }
}

package com.jingjia.server.availability;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.common.identity.Role;
import com.jingjia.server.catalog.PricingMode;
import com.jingjia.server.catalog.ServiceItemMapper;
import com.jingjia.server.catalog.ServiceItemTierRow;
import com.jingjia.server.catalog.ServiceTier;
import com.jingjia.server.catalog.TierPricingResolver;
import com.jingjia.server.cleaner.CleanerQualificationGate;
import com.jingjia.server.house.HouseEntity;
import com.jingjia.server.house.HouseMapper;
import com.jingjia.server.user.UserEntity;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import org.springframework.util.MultiValueMap;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class CleanerAvailabilityService {

    static final ZoneId SERVICE_ZONE = ZoneId.of("Asia/Shanghai");
    private static final String TIME_ZONE = "Asia/Shanghai";
    private static final int BUFFER_BEFORE_MINUTES = 15;
    private static final int BUFFER_AFTER_MINUTES = 15;
    private static final int MAX_SERVICE_ITEMS = 20;
    private static final Pattern DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern ENTITY_ID = Pattern.compile("^[1-9][0-9]{0,18}$");
    private static final Set<String> ALLOWED_PARAMS = Set.of(
            "date", "houseId", "serviceItemIds", "cleanerId");

    private final AvailabilityMapper mapper;
    private final HouseMapper houses;
    private final ServiceItemMapper serviceItems;
    private final UserMapper users;
    private final Clock clock;

    public CleanerAvailabilityService(AvailabilityMapper mapper,
                                      HouseMapper houses,
                                      ServiceItemMapper serviceItems,
                                      UserMapper users,
                                      Clock clock) {
        this.mapper = mapper;
        this.houses = houses;
        this.serviceItems = serviceItems;
        this.users = users;
        this.clock = clock;
    }

    public CleanerAvailabilityResult availability(long actorId, MultiValueMap<String, String> query) {
        assertEmployer(actorId);
        assertAllowedParams(query);
        String rawDate = query.getFirst("date");
        LocalDate date = parseDate(rawDate);
        long houseId = parseHouseId(query.getFirst("houseId"));
        HouseEntity house = houses.findOwned(houseId, actorId);
        if (house == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        List<Long> itemIds = parseServiceItemIds(query.getFirst("serviceItemIds"));
        Long cleanerFilter = parseOptionalCleanerId(query.getFirst("cleanerId"));
        int totalMinutes = resolveTotalMinutes(itemIds, house.getAreaSqm());

        Instant dayStart = date.atStartOfDay(SERVICE_ZONE).toInstant();
        Instant dayEnd = dayStart.plus(Duration.ofDays(1));
        LocalDate today = LocalDate.now(clock.withZone(SERVICE_ZONE));

        List<CleanerAvailability> cleaners = new ArrayList<>();
        for (CleanerRow cleaner : mapper.listCandidateCleaners(cleanerFilter)) {
            if (!CleanerQualificationGate.isQualified(cleaner.isEnabled(),
                    cleaner.getQualificationStatus(), cleaner.getHealthCertValidUntil(), today)) {
                continue;
            }
            List<ServiceStartRange> ranges = rangesFor(cleaner, dayStart, dayEnd, totalMinutes);
            if (ranges.isEmpty()) {
                continue;
            }
            cleaners.add(new CleanerAvailability(
                    String.valueOf(cleaner.getCleanerId()),
                    cleaner.getDisplayName(),
                    formatRatingAvg(cleaner.getRatingAvg()),
                    cleaner.getRatingCount() == null ? 0L : cleaner.getRatingCount(),
                    ranges));
        }
        cleaners.sort(Comparator.comparingLong(c -> Long.parseLong(c.cleanerId())));
        return new CleanerAvailabilityResult(rawDate, TIME_ZONE, totalMinutes, List.copyOf(cleaners));
    }

    // ------------------------------------------------------------------ 单个阿姨的可选起点

    private List<ServiceStartRange> rangesFor(CleanerRow cleaner, Instant dayStart, Instant dayEnd,
                                              int totalMinutes) {
        long lead = cleaner.getCommuteMinutes() + BUFFER_BEFORE_MINUTES;
        long tail = totalMinutes + BUFFER_AFTER_MINUTES;

        List<long[]> pieces = new ArrayList<>();
        for (WindowRow window : mapper.findWindows(cleaner.getCleanerId(),
                toUtc(dayStart), toUtc(dayEnd))) {
            Instant segStart = max(utc(window.getWindowStart()), dayStart);
            Instant segEnd = min(utc(window.getWindowEnd()), dayEnd);
            Instant lo = segStart.plus(Duration.ofMinutes(lead));
            Instant hi = segEnd.minus(Duration.ofMinutes(tail));
            if (!lo.isAfter(hi)) {
                pieces.add(new long[]{lo.toEpochMilli(), hi.toEpochMilli()});
            }
        }
        for (OccupiedRow reservation : mapper.findActiveReservations(cleaner.getCleanerId(),
                toUtc(dayStart.minus(Duration.ofMinutes(lead))),
                toUtc(dayEnd.plus(Duration.ofMinutes(tail))))) {
            long blockedLo = utc(reservation.getOccupiedStart())
                    .minus(Duration.ofMinutes(tail)).toEpochMilli();
            long blockedHi = utc(reservation.getEffectiveEnd())
                    .plus(Duration.ofMinutes(lead)).toEpochMilli();
            subtractOpen(pieces, blockedLo, blockedHi);
        }
        List<long[]> merged = sortAndMerge(pieces);
        if (merged.isEmpty()) {
            return List.of();
        }
        return merged.stream()
                .map(p -> new ServiceStartRange(
                        UtcTimes.format(Instant.ofEpochMilli(p[0])),
                        UtcTimes.format(Instant.ofEpochMilli(p[1]))))
                .toList();
    }

    /** 从闭区间集合里扣除开区间 {@code (a, b)}；端点保留。 */
    private static void subtractOpen(List<long[]> pieces, long a, long b) {
        List<long[]> next = new ArrayList<>();
        for (long[] piece : pieces) {
            if (a >= piece[1] || b <= piece[0]) {
                next.add(piece);
                continue;
            }
            if (a > piece[0]) {
                next.add(new long[]{piece[0], Math.min(a, piece[1])});
            }
            if (b < piece[1]) {
                next.add(new long[]{Math.max(b, piece[0]), piece[1]});
            }
        }
        pieces.clear();
        pieces.addAll(next);
    }

    private static List<long[]> sortAndMerge(List<long[]> pieces) {
        if (pieces.isEmpty()) {
            return List.of();
        }
        List<long[]> sorted = new ArrayList<>(pieces);
        sorted.sort(Comparator.comparingLong(p -> p[0]));
        List<long[]> merged = new ArrayList<>();
        for (long[] piece : sorted) {
            if (merged.isEmpty() || piece[0] > merged.get(merged.size() - 1)[1]) {
                merged.add(new long[]{piece[0], piece[1]});
            } else {
                long[] last = merged.get(merged.size() - 1);
                last[1] = Math.max(last[1], piece[1]);
            }
        }
        return merged;
    }

    // ------------------------------------------------------------------ 目录与工时

    private int resolveTotalMinutes(List<Long> itemIds, BigDecimal areaSqm) {
        Map<Long, CatalogItemRow> itemById = new HashMap<>();
        for (CatalogItemRow row : mapper.findCatalogItems(itemIds)) {
            itemById.put(row.getId(), row);
        }
        Map<Long, List<ServiceTier>> tiersByItem = new HashMap<>();
        for (ServiceItemTierRow tier : serviceItems.listTiersByItemIds(itemIds)) {
            tiersByItem.computeIfAbsent(tier.getItemId(), k -> new ArrayList<>()).add(new ServiceTier(
                    tier.getTierNo(),
                    tier.getMinAreaSqm(),
                    tier.getMaxAreaSqm(),
                    tier.getPrice(),
                    tier.getDurationMinutes()));
        }
        int total = 0;
        for (Long id : itemIds) {
            CatalogItemRow item = itemById.get(id);
            if (item == null || !Boolean.TRUE.equals(item.getEnabled())) {
                throw ApiException.of(ErrorCode.SERVICE_ITEM_UNAVAILABLE);
            }
            PricingMode mode = item.getPricingMode();
            ServiceTier tier = TierPricingResolver.resolve(
                    mode, tiersByItem.getOrDefault(id, List.of()), areaSqm);
            total = Math.addExact(total, tier.durationMinutes());
        }
        return total;
    }

    // ------------------------------------------------------------------ 入参校验

    private void assertEmployer(long actorId) {
        UserEntity user = users.findById(actorId);
        if (user == null || !user.isEnabled()) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        if (user.getRole() != Role.EMPLOYER) {
            throw ApiException.of(ErrorCode.FORBIDDEN);
        }
    }

    private static void assertAllowedParams(MultiValueMap<String, String> query) {
        for (var entry : query.entrySet()) {
            String name = entry.getKey();
            if (!ALLOWED_PARAMS.contains(name) || entry.getValue().size() != 1) {
                throw ApiException.invalid(FieldErrors.notAllowed(
                        "/" + name, "本接口不接受该参数或重复参数"));
            }
        }
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isEmpty()) {
            throw ApiException.invalid(FieldErrors.required("/date"));
        }
        if (!DATE.matcher(raw).matches()) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/date", "必须为 YYYY-MM-DD 格式的日期"));
        }
        try {
            return LocalDate.parse(raw);
        } catch (DateTimeException e) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/date", "必须为真实存在的 YYYY-MM-DD 日期"));
        }
    }

    private static long parseHouseId(String raw) {
        if (raw == null || raw.isEmpty()) {
            throw ApiException.invalid(FieldErrors.required("/houseId"));
        }
        return parseId(raw, "houseId");
    }

    private static Long parseOptionalCleanerId(String raw) {
        if (raw == null) {
            return null;
        }
        if (raw.isEmpty()) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/cleanerId", "必须为无前导零的十进制正整数"));
        }
        return parseId(raw, "cleanerId");
    }

    private static long parseId(String raw, String field) {
        String value = raw.trim();
        if (!ENTITY_ID.matcher(value).matches()) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/" + field, "必须为无前导零的十进制正整数"));
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/" + field, "超出支持的整数范围"));
        }
    }

    private static List<Long> parseServiceItemIds(String raw) {
        if (raw == null) {
            throw ApiException.invalid(FieldErrors.required("/serviceItemIds"));
        }
        if (raw.isBlank()) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/serviceItemIds", "必须为逗号分隔的保洁项目ID"));
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (String part : raw.split(",", -1)) {
            String value = part.trim();
            if (!ENTITY_ID.matcher(value).matches()) {
                throw ApiException.invalid(FieldErrors.invalidFormat(
                        "/serviceItemIds", "项目ID必须为无前导零的十进制正整数"));
            }
            long id;
            try {
                id = Long.parseLong(value);
            } catch (NumberFormatException e) {
                throw ApiException.invalid(FieldErrors.outOfRange(
                        "/serviceItemIds", "项目ID超出支持的整数范围"));
            }
            ids.add(id);
        }
        if (ids.size() > MAX_SERVICE_ITEMS) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/serviceItemIds", "去重后最多 " + MAX_SERVICE_ITEMS + " 项"));
        }
        return List.copyOf(ids);
    }

    private static String formatRatingAvg(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static Instant utc(LocalDateTime value) {
        return value.toInstant(ZoneOffset.UTC);
    }

    private static LocalDateTime toUtc(Instant value) {
        return LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static Instant max(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }

    private static Instant min(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }
}

package com.jingjia.server.conversation;

import com.jingjia.ai.conversation.ConversationAssistant;
import com.jingjia.server.catalog.AreaFormat;
import com.jingjia.server.house.HouseEntity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 经本轮证据与对象权限复核的业务快照，独立于滑动记忆窗口。 */
public record ConversationFacts(
        String houseId,
        String layout,
        String areaSqm,
        String address,
        List<String> needs,
        String preferredTimeText,
        List<String> serviceItemIds) {

    private static final Pattern NUMBER = Pattern.compile("[0-9]+(?:\\.[0-9]+)?");
    private static final Set<String> FIELDS = Set.of(
            "houseId", "layout", "areaSqm", "address", "needs", "need",
            "preferredTimeText", "serviceItemIds", "serviceItemId");

    public ConversationFacts {
        needs = needs == null ? List.of() : List.copyOf(needs);
        serviceItemIds = serviceItemIds == null ? List.of() : List.copyOf(serviceItemIds);
    }

    public static ConversationFacts empty() {
        return new ConversationFacts(null, null, null, null, List.of(), null, List.of());
    }

    ConversationFacts apply(long actor, String message, ConversationAssistant.Prepared prepared,
                            ConversationTools tools) {
        var reply = prepared.reply();
        if (reply == null || reply.reply() == null || reply.reply().isBlank()
                || reply.reply().length() > 1200
                || reply.updates() == null || reply.updates().size() > 20) {
            throw new IllegalArgumentException("Invalid assistant reply");
        }
        String house = houseId;
        String roomLayout = layout;
        String area = areaSqm;
        String place = address;
        String time = preferredTimeText;
        var newNeeds = new LinkedHashSet<>(needs);
        var newServices = new LinkedHashSet<>(serviceItemIds);
        boolean houseChanged = false;
        for (var update : reply.updates()) {
            if (update == null || update.field() == null || update.value() == null
                    || update.value().isBlank() || update.value().length() > 200
                    || update.evidence() == null || update.evidence().isBlank()
                    || update.evidence().length() > 250) {
                throw new IllegalArgumentException("Invalid fact update");
            }
            if (!FIELDS.contains(update.field())) {
                continue;
            }
            boolean user = message.contains(update.evidence());
            boolean trusted = prepared.toolEvidence().stream()
                    .anyMatch(evidence -> evidence.contains(update.evidence()));
            if (!user && !trusted) {
                continue;
            }
            String value = update.value().strip();
            switch (update.field()) {
                case "houseId" -> {
                    if (!value.matches("[1-9][0-9]{0,18}")
                            || !update.evidence().contains(value)
                            || !tools.ownHouse(actor, value)) {
                        continue;
                    }
                    house = value;
                    houseChanged = true;
                }
                case "layout" -> {
                    if (value.length() <= 64
                            && (user || update.evidence().contains(value))) {
                        roomLayout = value;
                    }
                }
                case "areaSqm" -> {
                    BigDecimal parsed = area(value);
                    if (parsed != null
                            && areaEvidence(update.evidence(), parsed)) {
                        area = parsed.setScale(2, RoundingMode.HALF_UP).toPlainString();
                    }
                }
                case "address" -> {
                    if (value.length() <= 500
                            && (user || update.evidence().contains(value))) {
                        place = value;
                    }
                }
                case "needs", "need" -> {
                    if (value.length() <= 200 && newNeeds.size() < 20) {
                        newNeeds.add(value);
                    }
                }
                case "preferredTimeText" -> {
                    if (value.length() <= 200) {
                        time = value;
                    }
                }
                case "serviceItemIds", "serviceItemId" -> {
                    for (String id : serviceValues(value)) {
                        if (newServices.size() < 8
                                && update.evidence().contains(id)
                                && tools.serviceExists(id)) {
                            newServices.add(id);
                        }
                    }
                }
                default -> {
                }
            }
        }
        if (houseChanged) {
            HouseEntity owned = tools.house(actor, house);
            if (owned == null) {
                house = this.houseId;
            } else {
                roomLayout = owned.getLayout();
                area = owned.getAreaSqm() == null
                        ? null
                        : AreaFormat.normalize(owned.getAreaSqm()).toPlainString();
                place = owned.getAddress();
            }
        }
        return new ConversationFacts(house, roomLayout, area, place,
                List.copyOf(newNeeds), time, List.copyOf(newServices));
    }

    public List<String> missing() {
        var missing = new ArrayList<String>();
        if (houseId == null) {
            missing.add("houseId");
        }
        if (address == null) {
            missing.add("address");
        }
        if (preferredTimeText == null) {
            missing.add("preferredTimeText");
        }
        if (serviceItemIds.isEmpty()) {
            missing.add("serviceItemIds");
        }
        return List.copyOf(missing);
    }

    private static BigDecimal area(String value) {
        try {
            BigDecimal parsed = new BigDecimal(value).setScale(2, RoundingMode.HALF_UP);
            if (parsed.compareTo(new BigDecimal("10")) < 0
                    || parsed.compareTo(new BigDecimal("1000")) > 0) {
                return null;
            }
            return parsed;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean areaEvidence(String evidence, BigDecimal normalized) {
        if (evidence.contains(normalized.toPlainString())) {
            return true;
        }
        Matcher matcher = NUMBER.matcher(evidence);
        while (matcher.find()) {
            try {
                if (new BigDecimal(matcher.group()).compareTo(normalized) == 0) {
                    return true;
                }
            } catch (NumberFormatException ignored) {
                // 继续扫描其他数字
            }
        }
        return false;
    }

    private static List<String> serviceValues(String value) {
        String raw = value.strip();
        if (raw.startsWith("[") && raw.endsWith("]")) {
            var ids = new ArrayList<String>();
            Matcher matcher = Pattern.compile("([1-9][0-9]{0,18})|\\\"([1-9][0-9]{0,18})\\\"")
                    .matcher(raw);
            while (matcher.find()) {
                ids.add(matcher.group(1) != null ? matcher.group(1) : matcher.group(2));
            }
            return ids;
        }
        List<String> ids = new ArrayList<>();
        for (String part : raw.split("[,，\\s]+")) {
            if (part.matches("[1-9][0-9]{0,18}")) {
                ids.add(part);
            }
        }
        return ids;
    }
}

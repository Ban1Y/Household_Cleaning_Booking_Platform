package com.jingjia.server.catalog;

import com.jingjia.server.web.UtcTimes;

import java.util.Comparator;
import java.util.List;

/** ServiceItemRow + tier rows → ServiceItemView（公开与运营共用同一结构）。 */
public final class ServiceItemViews {

    private ServiceItemViews() {
    }

    public static ServiceItemView from(ServiceItemRow row, List<ServiceItemTierRow> tiers) {
        List<TierView> tierViews = tiers.stream()
                .sorted(Comparator.comparingInt(ServiceItemTierRow::getTierNo))
                .map(t -> new TierView(
                        t.getTierNo(),
                        AreaFormat.format(t.getMinAreaSqm()),
                        t.getMaxAreaSqm() == null ? null : AreaFormat.format(t.getMaxAreaSqm()),
                        MoneyFormat.format(t.getPrice()),
                        t.getDurationMinutes()))
                .toList();
        return new ServiceItemView(
                String.valueOf(row.getId()),
                row.getCode(),
                row.getName(),
                row.getDescription(),
                row.getPricingMode().name(),
                row.getCurrency(),
                row.isEnabled(),
                String.valueOf(row.getVersion()),
                tierViews,
                UtcTimes.format(row.getCreatedAt()),
                UtcTimes.format(row.getUpdatedAt()));
    }
}

package com.jingjia.server.catalog;

import com.jingjia.common.error.ApiException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TierPricingTest {

    private static final List<ServiceTier> DAILY_CLEAN_TIERS = TierRules.validate(
            PricingMode.AREA_TIER,
            List.of(
                    tier("0.00", "60.00", "128.00", 120),
                    tier("60.00", "90.00", "168.00", 150),
                    tier("90.00", "120.00", "208.00", 180),
                    tier("120.00", null, "258.00", 210)));

    private static ServiceTier tier(String min, String max, String price, int duration) {
        return new ServiceTier(0,
                new BigDecimal(min),
                max == null ? null : new BigDecimal(max),
                new BigDecimal(price),
                duration);
    }

    private static int resolveTierNo(String area) {
        return TierPricingResolver.resolve(
                PricingMode.AREA_TIER, DAILY_CLEAN_TIERS, new BigDecimal(area)).tierNo();
    }

    // ------------------------------------------------------------------ 阶梯解析

    @Test
    void areaTierResolutionCoversRequiredBoundarySamples() {
        assertThat(resolveTierNo("0")).isEqualTo(1);
        assertThat(resolveTierNo("59.99")).isEqualTo(1);
        assertThat(resolveTierNo("60.00")).isEqualTo(2);
        assertThat(resolveTierNo("89.50")).isEqualTo(2);
        assertThat(resolveTierNo("90.00")).isEqualTo(3);
        assertThat(resolveTierNo("119.99")).isEqualTo(3);
        assertThat(resolveTierNo("120.00")).isEqualTo(4);
        assertThat(resolveTierNo("1000.00")).isEqualTo(4);
    }

    @Test
    void areaTierRangesAreClosedOnLeftAndOpenOnRight() {
        ServiceTier second = TierPricingResolver.resolve(
                PricingMode.AREA_TIER, DAILY_CLEAN_TIERS, new BigDecimal("60.00"));
        assertThat(second.minAreaSqm()).isEqualByComparingTo("60.00");
        assertThat(second.maxAreaSqm()).isEqualByComparingTo("90.00");
        assertThat(second.price()).isEqualByComparingTo("168.00");
        assertThat(second.durationMinutes()).isEqualTo(150);

        ServiceTier last = TierPricingResolver.resolve(
                PricingMode.AREA_TIER, DAILY_CLEAN_TIERS, new BigDecimal("120.00"));
        assertThat(last.tierNo()).isEqualTo(4);
        assertThat(last.maxAreaSqm()).isNull();
        assertThat(last.price()).isEqualByComparingTo("258.00");
        assertThat(last.durationMinutes()).isEqualTo(210);
    }

    @Test
    void fixedModeReturnsSingleTierForAnyArea() {
        List<ServiceTier> fixed = TierRules.validate(
                PricingMode.FIXED,
                List.of(tier("0.00", null, "199.00", 90)));
        for (String area : List.of("0", "0.01", "60.00", "250.00", "1000.00")) {
            ServiceTier resolved = TierPricingResolver.resolve(
                    PricingMode.FIXED, fixed, new BigDecimal(area));
            assertThat(resolved.tierNo()).isEqualTo(1);
            assertThat(resolved.price()).isEqualByComparingTo("199.00");
            assertThat(resolved.durationMinutes()).isEqualTo(90);
        }
    }

    @Test
    void lineMinutesMultipliesDurationByQuantity() {
        assertThat(TierPricingResolver.lineMinutes(150, 3)).isEqualTo(450);
        assertThat(TierPricingResolver.lineMinutes(210, 1)).isEqualTo(210);
        assertThatThrownBy(() -> TierPricingResolver.lineMinutes(Integer.MAX_VALUE, 2))
                .isInstanceOf(ArithmeticException.class);
    }

    // ------------------------------------------------------------------ 阶梯规则

    @Test
    void areaTierRulesAcceptValidTiersAndRenumberThem() {
        List<ServiceTier> validated = TierRules.validate(
                PricingMode.AREA_TIER,
                List.of(
                        new ServiceTier(9, new BigDecimal("0"), new BigDecimal("60"), new BigDecimal("128"), 120),
                        new ServiceTier(9, new BigDecimal("60"), null, new BigDecimal("258"), 210)));
        assertThat(validated).hasSize(2);
        assertThat(validated.get(0).tierNo()).isEqualTo(1);
        assertThat(validated.get(1).tierNo()).isEqualTo(2);
        assertThat(validated.get(0).minAreaSqm()).isEqualByComparingTo("0.00");
        assertThat(validated.get(0).maxAreaSqm()).isEqualByComparingTo("60.00");
        assertThat(validated.get(1).maxAreaSqm()).isNull();
        assertThat(validated.get(0).price()).isEqualByComparingTo("128.00");
    }

    @Test
    void areaTierRejectsNonContiguousTiers() {
        assertRejected(PricingMode.AREA_TIER,
                List.of(tier("0.00", "60.00", "128.00", 120),
                        tier("90.00", null, "258.00", 210)),
                "/tiers/1/minAreaSqm");
    }

    @Test
    void areaTierRejectsFirstTierNotStartingAtZero() {
        assertRejected(PricingMode.AREA_TIER,
                List.of(tier("10.00", "60.00", "128.00", 120),
                        tier("60.00", null, "258.00", 210)),
                "/tiers/0/minAreaSqm");
    }

    @Test
    void areaTierRejectsLastTierWithMaxArea() {
        assertRejected(PricingMode.AREA_TIER,
                List.of(tier("0.00", "60.00", "128.00", 120),
                        tier("60.00", "120.00", "258.00", 210)),
                "/tiers/1/maxAreaSqm");
    }

    @Test
    void areaTierRejectsNonLastTierWithoutMaxArea() {
        assertRejected(PricingMode.AREA_TIER,
                List.of(tier("0.00", null, "128.00", 120),
                        tier("60.00", null, "258.00", 210)),
                "/tiers/0/maxAreaSqm");
    }

    @Test
    void areaTierRejectsTierWithMaxNotGreaterThanMin() {
        assertRejected(PricingMode.AREA_TIER,
                List.of(tier("0.00", "0.00", "128.00", 120)),
                "/tiers/0/maxAreaSqm");
        assertRejected(PricingMode.AREA_TIER,
                List.of(tier("0.00", "60.00", "128.00", 120),
                        tier("60.00", "50.00", "258.00", 210)),
                "/tiers/1/maxAreaSqm");
    }

    @Test
    void areaTierRejectsEmptyAndOverTenTiers() {
        assertRejected(PricingMode.AREA_TIER, List.of(), "/tiers");
        List<ServiceTier> eleven = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            eleven.add(tier("0.00", "10.00", "128.00", 120));
        }
        assertRejected(PricingMode.AREA_TIER, eleven, "/tiers");
    }

    @Test
    void fixedRulesRequireExactlyOneUnboundedTierStartingAtZero() {
        assertRejected(PricingMode.FIXED,
                List.of(tier("0.00", null, "199.00", 90),
                        tier("60.00", null, "299.00", 120)),
                "/tiers");
        assertRejected(PricingMode.FIXED,
                List.of(tier("10.00", null, "199.00", 90)),
                "/tiers/0/minAreaSqm");
        assertRejected(PricingMode.FIXED,
                List.of(tier("0.00", "60.00", "199.00", 90)),
                "/tiers/0/maxAreaSqm");
    }

    @Test
    void tierFieldBoundsAreEnforced() {
        assertRejected(PricingMode.FIXED,
                List.of(tier("0.00", null, "100000.00", 90)),
                "/tiers/0/price");
        assertRejected(PricingMode.FIXED,
                List.of(tier("0.00", null, "199.00", 0)),
                "/tiers/0/durationMinutes");
        assertRejected(PricingMode.FIXED,
                List.of(tier("0.00", null, "199.00", 1441)),
                "/tiers/0/durationMinutes");
    }

    // ------------------------------------------------------------------ 格式工具

    @Test
    void areaAndMoneyFormatsKeepTwoDecimals() {
        assertThat(AreaFormat.format(new BigDecimal("118.5"))).isEqualTo("118.50");
        assertThat(AreaFormat.format(new BigDecimal("0"))).isEqualTo("0.00");
        assertThat(AreaFormat.normalize(new BigDecimal("118.5"))).isEqualByComparingTo("118.50");
        assertThat(MoneyFormat.format(new BigDecimal("128"))).isEqualTo("128.00");
        assertThat(MoneyFormat.format(new BigDecimal("99.9"))).isEqualTo("99.90");
        assertThat(MoneyFormat.normalize(new BigDecimal("99.9"))).isEqualByComparingTo("99.90");
    }

    private static void assertRejected(PricingMode mode, List<ServiceTier> tiers, String pointer) {
        assertThatThrownBy(() -> TierRules.validate(mode, tiers))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.fieldErrors())
                            .extracting(f -> f.field())
                            .contains(pointer);
                });
    }
}

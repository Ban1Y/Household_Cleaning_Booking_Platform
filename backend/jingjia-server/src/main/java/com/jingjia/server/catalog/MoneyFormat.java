package com.jingjia.server.catalog;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 金额输出/规范化：两位小数字符串（如 {@code "168.00"}）。 */
public final class MoneyFormat {

    private MoneyFormat() {
    }

    public static String format(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    public static BigDecimal normalize(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}

package com.jingjia.server.catalog;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 面积输出/规范化：恒两位小数字符串（如 {@code "118.50"}）。 */
public final class AreaFormat {

    private AreaFormat() {
    }

    public static String format(BigDecimal areaSqm) {
        return areaSqm.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    public static BigDecimal normalize(BigDecimal areaSqm) {
        return areaSqm.setScale(2, RoundingMode.UNNECESSARY);
    }
}

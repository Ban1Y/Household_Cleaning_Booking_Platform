package com.jingjia.server.order;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.FieldErrors;

/** 订单路径参数与动作入参的公共校验。 */
public final class OrderInputs {

    private OrderInputs() {
    }

    public static long id(String value) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/orderId", "必须为无前导零的十进制正整数"));
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange("/orderId", "超出支持的整数范围"));
        }
    }
}

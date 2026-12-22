package com.jingjia.server.task;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.FieldErrors;

public final class JobInputs {

    private JobInputs() {
    }

    public static long id(String value, String field) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
            throw ApiException.invalid(FieldErrors.invalidFormat(
                    "/" + field, "必须为无前导零的十进制正整数"));
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw ApiException.invalid(FieldErrors.outOfRange(
                    "/" + field, "超出支持的整数范围"));
        }
    }
}

package com.jingjia.ai.booking;

import java.util.List;

/** 模型输出的结构与边界二次校验；原文证据与时间范围由服务端后处理。 */
public final class DraftValidator {

    private DraftValidator() {
    }

    public static BookingDraft validate(BookingDraft draft) {
        check(draft != null && draft.houseHints() != null);
        var hints = draft.houseHints();
        optional(hints.layout(), 64);
        optional(hints.labelHint(), 64);
        optional(hints.addressHint(), 255);
        strings(draft.needs(), 20, 200);
        optional(draft.preferredTimeText(), 200);
        strings(draft.limitations(), 10, 200);
        check(draft.evidenceSpans() != null && draft.evidenceSpans().size() <= 50);
        for (var span : draft.evidenceSpans()) {
            check(span != null && span.field() != null && !span.field().isBlank()
                    && span.field().length() <= 64);
            check(span.text() != null && !span.text().isBlank()
                    && span.text().length() <= 4000);
        }
        if (draft.preferredTimeRange() != null) {
            check(draft.preferredTimeRange().earliest() == null
                    || draft.preferredTimeRange().earliest().length() <= 64);
            check(draft.preferredTimeRange().latest() == null
                    || draft.preferredTimeRange().latest().length() <= 64);
        }
        return draft;
    }

    private static void optional(String value, int max) {
        if (value != null) {
            check(!value.isBlank() && value.codePointCount(0, value.length()) <= max);
        }
    }

    private static void strings(List<String> values, int max, int maxLength) {
        check(values != null && values.size() <= max);
        for (String value : values) {
            check(value != null);
            optional(value, maxLength);
        }
    }

    private static void check(boolean value) {
        if (!value) {
            throw new DraftValidationException();
        }
    }
}

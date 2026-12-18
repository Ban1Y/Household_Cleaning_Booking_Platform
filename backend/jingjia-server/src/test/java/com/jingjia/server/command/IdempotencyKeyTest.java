package com.jingjia.server.command;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotencyKeyTest {

    @Test
    void acceptsBoundaryValues() {
        assertThat(IdempotencyKey.parse("abcdefgh").value()).isEqualTo("abcdefgh");
        assertThat(IdempotencyKey.parse("house-key-0001").value()).isEqualTo("house-key-0001");
        assertThat(IdempotencyKey.parse("A".repeat(64)).value()).hasSize(64);
    }

    @Test
    void rejectsMissingKeyAsRequired() {
        for (String raw : new String[]{null, ""}) {
            assertThatThrownBy(() -> IdempotencyKey.parse(raw))
                    .isInstanceOfSatisfying(ApiException.class, ex -> {
                        assertThat(ex.errorCode()).isEqualTo(ErrorCode.INVALID_ARGUMENT);
                        assertThat(ex.fieldErrors()).hasSize(1);
                        assertThat(ex.fieldErrors().get(0).field()).isEqualTo("/headers/Idempotency-Key");
                        assertThat(ex.fieldErrors().get(0).code()).isEqualTo(FieldErrorCode.REQUIRED);
                    });
        }
    }

    @Test
    void rejectsInvalidFormat() {
        for (String raw : new String[]{
                "short7c", "A".repeat(65), "abc.defgh", "abc:defgh", "abc defgh", "abc/defgh", "中文幂等键abcd"}) {
            assertThatThrownBy(() -> IdempotencyKey.parse(raw))
                    .isInstanceOfSatisfying(ApiException.class, ex -> {
                        assertThat(ex.errorCode()).isEqualTo(ErrorCode.INVALID_ARGUMENT);
                        assertThat(ex.fieldErrors().get(0).field()).isEqualTo("/headers/Idempotency-Key");
                        assertThat(ex.fieldErrors().get(0).code()).isEqualTo(FieldErrorCode.INVALID_FORMAT);
                    });
        }
    }
}

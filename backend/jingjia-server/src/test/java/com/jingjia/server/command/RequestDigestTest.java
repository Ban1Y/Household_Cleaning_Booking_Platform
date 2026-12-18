package com.jingjia.server.command;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestDigestTest {

    private final RequestDigest digest = new RequestDigest(JsonMapper.builder().build());

    @Test
    void canonicalJsonSortsKeysAndDropsWhitespace() {
        assertThat(digest.canonicalJson(Map.of("b", 1, "a", List.of("x", true, Map.of("z", "1", "y", "2")))))
                .isEqualTo("{\"a\":[\"x\",true,{\"y\":\"2\",\"z\":\"1\"}],\"b\":1}");
        assertThat(digest.canonicalJson(null)).isEqualTo("null");
    }

    @Test
    void computeMatchesSpecFormula() throws Exception {
        CommandSpec spec = CommandSpec.of("createHouse", "post", "/api/v1/houses");
        String canonical = digest.canonicalJson(Map.of("areaSqm", "118.50", "label", "自住房"));
        String expected = sha256("POST/api/v1/houses" + canonical);
        assertThat(digest.compute(spec, Map.of("label", "自住房", "areaSqm", "118.50"))).isEqualTo(expected);
    }

    @Test
    void computeWithContentHashHashesInnerCanonical() throws Exception {
        CommandSpec spec = CommandSpec.of("uploadCertificate", "POST", "/api/v1/cleaner/certificates");
        Map<String, Object> content = Map.of("fileName", "a.pdf", "fileSha256", "abc");
        String expected = sha256("POST/api/v1/cleaner/certificates"
                + sha256(digest.canonicalJson(content)));
        assertThat(digest.computeWithContentHash(spec, content)).isEqualTo(expected);
    }

    @Test
    void rejectsFloatingPointValues() {
        assertThatThrownBy(() -> digest.compute(CommandSpec.of("x", "POST", "/api/v1/x"), Map.of("amount", 1.5)))
                .isInstanceOf(IllegalStateException.class);
    }

    private static String sha256(String text) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
    }
}

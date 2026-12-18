package com.jingjia.server.house;

import tools.jackson.databind.JsonNode;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * updateHouse 的请求体。
 *
 * <p>省略＝不修改，显式 null＝400 NULL_NOT_ALLOWED；字段 setter 收 {@link JsonNode}
 * 用于拦下「版本写成 JSON 数值」这类类型错误。
 */
public class HouseUpdateRequest {

    private String expectedRowVersion;
    private String label;
    private String layout;
    private String areaSqm;
    private String address;

    private final Set<String> present = new LinkedHashSet<>();
    private final Set<String> wrongType = new LinkedHashSet<>();

    public String getExpectedRowVersion() {
        return expectedRowVersion;
    }

    public void setExpectedRowVersion(JsonNode node) {
        present.add("expectedRowVersion");
        expectedRowVersion = readString(node, "expectedRowVersion");
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(JsonNode node) {
        present.add("label");
        label = readString(node, "label");
    }

    public String getLayout() {
        return layout;
    }

    public void setLayout(JsonNode node) {
        present.add("layout");
        layout = readString(node, "layout");
    }

    public String getAreaSqm() {
        return areaSqm;
    }

    public void setAreaSqm(JsonNode node) {
        present.add("areaSqm");
        areaSqm = readString(node, "areaSqm");
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(JsonNode node) {
        present.add("address");
        address = readString(node, "address");
    }

    public boolean has(String field) {
        return present.contains(field);
    }

    public boolean hasWrongType(String field) {
        return wrongType.contains(field);
    }

    private String readString(JsonNode node, String field) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isString()) {
            wrongType.add(field);
            return null;
        }
        return node.stringValue();
    }
}

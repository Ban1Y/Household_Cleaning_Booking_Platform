package com.jingjia.server.house;

import tools.jackson.databind.JsonNode;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * createHouse 的请求体。
 *
 * <p>用 setter 记账把「省略」与「显式 null」分开；字段 setter 收 {@link JsonNode}
 * 是为了识别 JSON 数值——Jackson 默认会把数字强制转成 String，那样 {@code "areaSqm": 89.5}
 * 会被悄悄当成字符串收下，违反契约的 INVALID_TYPE 口径。
 */
public class HouseCreateRequest {

    private String label;
    private String layout;
    private String areaSqm;
    private String address;

    private final Set<String> present = new LinkedHashSet<>();
    private final Set<String> wrongType = new LinkedHashSet<>();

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

package com.jingjia.ai.booking;

public class DraftValidationException extends RuntimeException {

    public DraftValidationException() {
        super("模型输出不符合预约草稿约束");
    }
}

package com.jingjia.server.ai;

import org.springframework.stereotype.Service;

import java.util.Set;

/** 每次 AI 调用统一写 t_ai_call_log；记录本身不含提示词、原文或文件路径。 */
@Service
public class AiCallLogService {

    private static final Set<String> SCENES = Set.of(
            "BOOKING_DRAFT", "QUOTE_ANALYSIS", "HISTORY_QUESTION", "KNOWLEDGE_INDEX");
    private static final Set<String> OUTCOMES = Set.of(
            "SUCCEEDED", "FAILED", "TIMEOUT", "VALIDATION_FAILED");

    private final AiCallMapper mapper;

    public AiCallLogService(AiCallMapper mapper) {
        this.mapper = mapper;
    }

    public long insert(AiCallRow row) {
        if (row == null) {
            throw new IllegalArgumentException("AI call log row required");
        }
        if (!SCENES.contains(row.scene)) {
            throw new IllegalArgumentException("Invalid AI scene: " + row.scene);
        }
        if (!OUTCOMES.contains(row.outcome)) {
            throw new IllegalArgumentException("Invalid AI outcome: " + row.outcome);
        }
        if (row.inputHash == null || !row.inputHash.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException("AI call log requires sha256 input hash");
        }
        if (row.promptVersion == null || row.promptVersion.isBlank()
                || row.promptVersion.length() > 64) {
            throw new IllegalArgumentException("Invalid prompt version");
        }
        if (row.modelId == null || row.modelId.isBlank()) {
            row.modelId = "unknown";
        }
        if (row.modelId.length() > 128) {
            row.modelId = row.modelId.substring(0, 128);
        }
        if (row.errorCode != null && row.errorCode.length() > 64) {
            row.errorCode = row.errorCode.substring(0, 64);
        }
        mapper.insert(row);
        return row.id == null ? 0 : row.id;
    }
}

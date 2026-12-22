package com.jingjia.ai.analysis;

import com.jingjia.ai.knowledge.Evidence;

import java.util.List;

/** 只读输入仅含报价快照与服务项，不含地址和联系方式；不提供写业务工具。 */
public interface QuoteAnalyzer {

    record Context(
            String quoteId,
            String version,
            String contentHash,
            String serviceCodes,
            String quoteJson) {
    }

    record Finding(
            String code,
            String severity,
            String title,
            String detail,
            List<String> citationIds) {
    }

    record Citation(
            String citationId,
            String documentKey,
            String version,
            String sourceLocator,
            String title) {
    }

    record Result(
            List<Finding> findings,
            List<String> missingEvidence,
            List<Citation> citations,
            List<String> limitations) {
    }

    record Answer(
            Result result,
            String model,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens) {
    }

    Answer analyze(Context quote, List<Evidence> candidates);
}

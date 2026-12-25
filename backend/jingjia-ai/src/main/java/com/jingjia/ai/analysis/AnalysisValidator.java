package com.jingjia.ai.analysis;

import com.jingjia.ai.knowledge.Evidence;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 校验分析输出结构，并把引用约束在本次授权证据集合内；非法引用剔除并写入 missingEvidence。 */
public final class AnalysisValidator {

    private static final Set<String> SEVERITIES = Set.of("INFO", "WARN", "HIGH");
    private static final String DEFAULT_LIMITATION = "分析结果仅供参考，不构成定价依据";

    private AnalysisValidator() {
    }

    public static QuoteAnalyzer.Result validate(QuoteAnalyzer.Result result,
                                                List<Evidence> candidates) {
        if (result == null || result.findings() == null || result.citations() == null
                || result.missingEvidence() == null || result.limitations() == null
                || result.findings().size() > 50 || result.citations().size() > 50
                || result.missingEvidence().size() > 50 || result.limitations().size() > 10
                || candidates == null || candidates.size() > 50) {
            throw new InvalidAnalysisException();
        }
        for (String limitation : result.limitations()) {
            if (!text(limitation, 500)) {
                throw new InvalidAnalysisException();
            }
        }
        var missing = new LinkedHashSet<String>();
        for (String item : result.missingEvidence()) {
            if (!text(item, 500)) {
                throw new InvalidAnalysisException();
            }
            missing.add(item);
        }
        Map<String, QuoteAnalyzer.Citation> validById = new LinkedHashMap<>();
        for (QuoteAnalyzer.Citation citation : result.citations()) {
            if (citation == null || !text(citation.citationId(), 32)
                    || validById.containsKey(citation.citationId())) {
                throw new InvalidAnalysisException();
            }
            Evidence matched = match(citation, candidates);
            if (matched == null) {
                addMissing(missing, "引用未在本次证据集合中：" + label(citation));
                continue;
            }
            validById.put(citation.citationId(), new QuoteAnalyzer.Citation(
                    citation.citationId(),
                    matched.documentKey(),
                    matched.version(),
                    matched.sourceLocator(),
                    matched.title()));
        }
        var findings = new ArrayList<QuoteAnalyzer.Finding>();
        boolean droppedForCitation = false;
        for (QuoteAnalyzer.Finding finding : result.findings()) {
            if (finding == null || !text(finding.code(), 64)
                    || !finding.code().matches("[A-Z][A-Z0-9_]{0,63}")
                    || !SEVERITIES.contains(finding.severity())
                    || !text(finding.title(), 200)
                    || !text(finding.detail(), 1000)
                    || finding.citationIds() == null
                    || finding.citationIds().size() > 10) {
                throw new InvalidAnalysisException();
            }
            var validIds = new LinkedHashSet<String>();
            for (String id : finding.citationIds()) {
                if (id == null || id.isBlank()) {
                    throw new InvalidAnalysisException();
                }
                if (validById.containsKey(id)) {
                    validIds.add(id);
                } else {
                    addMissing(missing, "引用未在本次证据集合中：" + id);
                }
            }
            if (validIds.isEmpty()) {
                droppedForCitation = true;
                continue;
            }
            findings.add(new QuoteAnalyzer.Finding(
                    finding.code(),
                    finding.severity(),
                    finding.title(),
                    finding.detail(),
                    List.copyOf(validIds)));
        }
        if (droppedForCitation) {
            addMissing(missing, "部分结论缺少有效引用，已剔除");
        }
        if (findings.isEmpty() && missing.isEmpty()) {
            addMissing(missing, "未找到可引用的资料支持分析结论");
        }
        List<String> limitations = result.limitations().isEmpty()
                ? List.of(DEFAULT_LIMITATION) : List.copyOf(result.limitations());
        return new QuoteAnalyzer.Result(
                List.copyOf(findings),
                List.copyOf(missing),
                List.copyOf(validById.values()),
                limitations);
    }

    private static Evidence match(QuoteAnalyzer.Citation citation, List<Evidence> candidates) {
        if (citation.documentKey() == null || citation.version() == null) {
            return null;
        }
        Evidence fallback = null;
        for (Evidence candidate : candidates) {
            if (Objects.equals(candidate.documentKey(), citation.documentKey())
                    && Objects.equals(candidate.version(), citation.version())) {
                if (fallback == null) {
                    fallback = candidate;
                }
                if (Objects.equals(candidate.sourceLocator(), citation.sourceLocator())
                        && Objects.equals(candidate.title(), citation.title())) {
                    return candidate;
                }
            }
        }
        return fallback;
    }

    private static String label(QuoteAnalyzer.Citation citation) {
        String key = citation.documentKey() == null ? "未知文档" : citation.documentKey();
        String version = citation.version() == null ? "?" : citation.version();
        return key + " v" + version;
    }

    private static void addMissing(Set<String> missing, String note) {
        if (missing.size() < 50) {
            missing.add(note.length() <= 500 ? note : note.substring(0, 500));
        }
    }

    private static boolean text(String value, int max) {
        return value != null && !value.isBlank()
                && value.codePointCount(0, value.length()) <= max;
    }

    public static class InvalidAnalysisException extends RuntimeException {
        public InvalidAnalysisException() {
            super("分析输出未通过校验");
        }
    }
}

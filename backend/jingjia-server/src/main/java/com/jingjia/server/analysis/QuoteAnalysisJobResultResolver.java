package com.jingjia.server.analysis;

import com.jingjia.server.task.JobResultResolver;
import com.jingjia.server.task.JobRow;
import org.springframework.stereotype.Component;

@Component
public class QuoteAnalysisJobResultResolver implements JobResultResolver {

    private final AnalysisMapper mapper;
    private final AnalysisResults results;

    public QuoteAnalysisJobResultResolver(AnalysisMapper mapper, AnalysisResults results) {
        this.mapper = mapper;
        this.results = results;
    }

    @Override
    public boolean supports(String type) {
        return "QUOTE_ANALYSIS".equals(type);
    }

    @Override
    public Result resolve(JobRow row) {
        if (!"SUCCEEDED".equals(row.status)) {
            return new Result(null, false, null);
        }
        AnalysisRow analysis = mapper.result(row.id);
        if (analysis == null) {
            return new Result(null, false, null);
        }
        String reason = results.stale(row, analysis);
        return new Result(results.result(analysis), reason != null, reason);
    }
}

package com.jingjia.server.analysis;

import java.time.LocalDateTime;

public class AnalysisRow {

    public long jobId;
    public long quoteId;
    public int quoteVersion;
    public String contentHash;
    public String findings;
    public String missingEvidence;
    public String citations;
    public String limitations;
    public String documentVersions;
    public LocalDateTime analyzedAt;
}

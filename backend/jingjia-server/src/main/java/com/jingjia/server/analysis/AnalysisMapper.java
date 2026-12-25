package com.jingjia.server.analysis;

import com.jingjia.server.task.JobRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AnalysisMapper {

    @Insert("INSERT INTO t_quote_analysis_result(job_id, quote_id, quote_version, content_hash, "
            + "findings, missing_evidence, citations, limitations, document_versions, analyzed_at, "
            + "created_at) VALUES(#{jobId}, #{quoteId}, #{quoteVersion}, #{contentHash}, "
            + "#{findings}, #{missingEvidence}, #{citations}, #{limitations}, #{documentVersions}, "
            + "UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))")
    int insert(AnalysisRow row);

    @Select("SELECT job_id, quote_id, quote_version, content_hash, findings, missing_evidence, "
            + "citations, limitations, document_versions, analyzed_at "
            + "FROM t_quote_analysis_result WHERE job_id = #{jobId}")
    AnalysisRow result(@Param("jobId") long jobId);

    @Select("SELECT id, type, business_key, actor_id, resource_id, payload, status, "
            + "attempts, retry_generation, next_run_at, created_at, updated_at "
            + "FROM t_background_job WHERE type = 'QUOTE_ANALYSIS' "
            + "AND actor_id = #{actorId} AND resource_id = #{quoteId} "
            + "ORDER BY id DESC LIMIT 1")
    JobRow latest(@Param("actorId") long actorId, @Param("quoteId") String quoteId);
}

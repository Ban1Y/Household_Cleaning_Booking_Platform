package com.jingjia.server.knowledge;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface KnowledgeMapper {

    String DOC = "d.id, d.document_key, d.version, d.title, d.topic_tags, d.source, "
            + "d.content_type, d.size_bytes, d.file_path, d.page_count, d.char_count, "
            + "d.published, d.stale_reason, d.latest_job_id, d.created_at, d.index_path, "
            + "d.index_space, d.embedding_model, d.embedding_dimensions, d.chunk_strategy, "
            + "h.desired_version, h.active_version, j.status AS index_status, "
            + "(SELECT COUNT(*) FROM t_document_chunk c WHERE c.document_id = d.id) AS chunk_count";
    String JOIN = " FROM t_knowledge_document d "
            + "JOIN t_knowledge_head h ON h.document_key = d.document_key "
            + "LEFT JOIN t_background_job j ON j.id = d.latest_job_id ";

    @Select("SELECT " + DOC + JOIN + "WHERE d.latest_job_id = #{job}")
    KnowledgeRow byJob(@Param("job") long job);

    @Select("SELECT " + DOC + JOIN + "WHERE d.id = #{id}")
    KnowledgeRow byId(@Param("id") long id);

    @Select({
            "<script>SELECT " + DOC + JOIN
                    + "WHERE 1=1 "
                    + "<if test='key != null'>AND d.document_key = #{key} </if>"
                    + "<if test='tag != null'>AND JSON_CONTAINS(d.topic_tags, JSON_QUOTE(#{tag})) </if>"
                    + "ORDER BY d.document_key ASC, d.version DESC, d.id DESC "
                    + "LIMIT #{limit} OFFSET #{offset}</script>"
    })
    List<KnowledgeRow> list(@Param("key") String key,
                            @Param("tag") String tag,
                            @Param("limit") int limit,
                            @Param("offset") int offset);

    @Select({
            "<script>SELECT COUNT(*) FROM t_knowledge_document d WHERE 1=1 "
                    + "<if test='key != null'>AND d.document_key = #{key} </if>"
                    + "<if test='tag != null'>AND JSON_CONTAINS(d.topic_tags, JSON_QUOTE(#{tag})) </if>"
                    + "</script>"
    })
    long count(@Param("key") String key, @Param("tag") String tag);

    @Select("SELECT " + DOC + JOIN
            + "WHERE d.version = h.active_version AND d.published = 1 "
            + "AND (JSON_CONTAINS(d.topic_tags, JSON_QUOTE('GENERIC')) "
            + "OR JSON_CONTAINS(d.topic_tags, JSON_QUOTE(#{tag}))) "
            + "ORDER BY d.document_key ASC LIMIT 101")
    List<KnowledgeRow> active(@Param("tag") String tag);

    @Select("SELECT " + DOC + JOIN
            + "WHERE d.version = h.active_version AND d.published = 1 "
            + "ORDER BY d.document_key ASC, d.version DESC")
    List<KnowledgeRow> allActive();

    @Select("SELECT " + DOC + JOIN
            + "WHERE d.document_key = #{key} AND d.version = #{version} "
            + "AND d.published = 1 AND h.active_version = #{version}")
    KnowledgeRow activeByKeyAndVersion(@Param("key") String key,
                                       @Param("version") int version);

    @Select({
            "<script>SELECT " + DOC + JOIN
                    + "WHERE d.published = 1 AND d.version = h.active_version "
                    + "AND (JSON_CONTAINS(d.topic_tags, JSON_QUOTE('GENERIC')) "
                    + "<if test='tags != null and tags.size() > 0'>"
                    + "<foreach collection='tags' item='tag'>"
                    + "OR JSON_CONTAINS(d.topic_tags, JSON_QUOTE(#{tag})) "
                    + "</foreach></if>) "
                    + "ORDER BY d.document_key ASC, d.version DESC LIMIT 101</script>"
    })
    List<KnowledgeRow> activeForTags(@Param("tags") List<String> tags);

    @Select({
            "<script>SELECT " + DOC + JOIN
                    + "WHERE d.published = 1 AND d.version = h.active_version "
                    + "AND (JSON_CONTAINS(d.topic_tags, JSON_QUOTE('GENERIC')) "
                    + "<if test='tags != null and tags.size() > 0'>"
                    + "<foreach collection='tags' item='tag'>"
                    + "OR JSON_CONTAINS(d.topic_tags, JSON_QUOTE(#{tag})) "
                    + "</foreach></if>) "
                    + "ORDER BY d.document_key ASC, d.version DESC LIMIT 101</script>"
    })
    List<KnowledgeRow> activeTags(@Param("tags") List<String> tags);

    @Insert("INSERT IGNORE INTO t_knowledge_head(document_key, desired_version, active_version, "
            + "created_at, updated_at) VALUES(#{key}, 1, NULL, UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))")
    int insertHeadIfAbsent(@Param("key") String key);

    @Select("SELECT desired_version FROM t_knowledge_head WHERE document_key = #{key}")
    Integer desired(@Param("key") String key);

    @Select("SELECT desired_version FROM t_knowledge_head WHERE document_key = #{key} FOR UPDATE")
    Integer lockHead(@Param("key") String key);

    @Update("UPDATE t_knowledge_head SET desired_version = #{version}, updated_at = UTC_TIMESTAMP(3) "
            + "WHERE document_key = #{key} AND desired_version = #{previous}")
    int advance(@Param("key") String key,
                @Param("previous") int previous,
                @Param("version") int version);

    @Insert("INSERT INTO t_knowledge_document(document_key, version, title, topic_tags, source, "
            + "content_type, size_bytes, file_path, published, latest_job_id, created_at) "
            + "VALUES(#{documentKey}, #{version}, #{title}, #{topicTags}, "
            + "#{source,jdbcType=VARCHAR}, #{contentType}, #{sizeBytes}, #{filePath}, 0, "
            + "#{latestJobId,jdbcType=BIGINT}, UTC_TIMESTAMP(3))")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(KnowledgeRow row);

    @Update("UPDATE t_knowledge_document SET latest_job_id = #{jobId} WHERE id = #{id}")
    int setLatestJob(@Param("id") long id, @Param("jobId") long jobId);

    @Update("UPDATE t_knowledge_document SET page_count = #{pages}, char_count = #{chars}, "
            + "parsed_page_count = #{pages}, parsed_char_count = #{chars}, "
            + "index_path = #{path,jdbcType=VARCHAR}, index_space = #{space,jdbcType=VARCHAR}, "
            + "embedding_model = #{model,jdbcType=VARCHAR}, "
            + "embedding_dimensions = #{dimensions,jdbcType=INTEGER}, "
            + "chunk_strategy = #{strategy} WHERE id = #{id}")
    int indexed(@Param("id") long id,
                @Param("pages") int pages,
                @Param("chars") int chars,
                @Param("path") String path,
                @Param("space") String space,
                @Param("model") String model,
                @Param("dimensions") Integer dimensions,
                @Param("strategy") String strategy);

    @Update("UPDATE t_knowledge_document SET parsed_page_count = #{pages}, "
            + "parsed_char_count = #{chars} WHERE latest_job_id = #{job}")
    int actual(@Param("job") long job, @Param("pages") int pages, @Param("chars") int chars);

    @Update("DELETE FROM t_document_chunk WHERE document_id = #{documentId}")
    int deleteChunks(@Param("documentId") long documentId);

    @Insert("INSERT INTO t_document_chunk(document_id, version, chunk_key, source_locator, "
            + "text_hash, text_content, created_at) VALUES(#{document}, #{version}, #{key}, "
            + "#{locator}, #{hash}, #{text}, UTC_TIMESTAMP(3))")
    int chunk(@Param("document") long document,
              @Param("version") int version,
              @Param("key") String key,
              @Param("locator") String locator,
              @Param("hash") String hash,
              @Param("text") String text);

    @Update("UPDATE t_knowledge_document SET published = 0, stale_reason = 'SUPERSEDED' "
            + "WHERE document_key = #{key} AND id <> #{excludeId} AND published = 1")
    int markOldSuperseded(@Param("key") String key, @Param("excludeId") long excludeId);

    @Update("UPDATE t_knowledge_document SET published = 1, stale_reason = NULL WHERE id = #{id}")
    int markCurrentActive(@Param("id") long id);

    @Update("UPDATE t_knowledge_head SET active_version = #{version}, updated_at = UTC_TIMESTAMP(3) "
            + "WHERE document_key = #{key}")
    int activate(@Param("key") String key, @Param("version") int version);

    @Select("SELECT d.id, d.page_count, d.char_count, "
            + "(SELECT COUNT(*) FROM t_document_chunk c WHERE c.document_id = d.id) AS chunks, "
            + "(SELECT COUNT(*) FROM t_document_chunk c WHERE c.document_id = d.id "
            + "AND c.version <> d.version) AS invalid_chunks "
            + "FROM t_knowledge_document d WHERE d.document_key = #{key} "
            + "AND d.version = #{version} AND d.latest_job_id = #{job}")
    PublicationDocument document(@Param("key") String key,
                                 @Param("version") int version,
                                 @Param("job") long job);

    class PublicationDocument {
        public long id;
        public Integer pageCount;
        public Integer charCount;
        public long chunks;
        public long invalidChunks;
    }
}

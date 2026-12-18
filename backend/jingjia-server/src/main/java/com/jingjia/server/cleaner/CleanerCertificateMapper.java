package com.jingjia.server.cleaner;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface CleanerCertificateMapper {

    String COLUMNS = "id, cleaner_id, cert_type, cert_no, issuing_authority, valid_from, valid_until, "
            + "file_path, file_name, content_type, size_bytes, file_hash, review_status, reviewed_by, "
            + "reviewed_at, reject_reason, row_version, created_at, updated_at";

    String ADMIN_COLUMNS = "cert.id, cert.cleaner_id, cert.cert_type, cert.cert_no, cert.issuing_authority, "
            + "cert.valid_from, cert.valid_until, cert.file_path, cert.file_name, cert.content_type, "
            + "cert.size_bytes, cert.file_hash, cert.review_status, cert.reviewed_by, cert.reviewed_at, "
            + "cert.reject_reason, cert.row_version, cert.created_at, cert.updated_at, "
            + "c.display_name AS cleaner_name, u.login_name AS cleaner_login_name";

    String ADMIN_FROM = "FROM t_cleaner_certificate cert "
            + "JOIN t_cleaner c ON c.user_id = cert.cleaner_id "
            + "JOIN t_user u ON u.id = cert.cleaner_id ";

    String ADMIN_FILTER = "<where>"
            + "<if test=\"reviewStatus != null\"> AND cert.review_status = #{reviewStatus}</if>"
            + "<if test=\"cleanerId != null\"> AND cert.cleaner_id = #{cleanerId}</if>"
            + "<if test=\"certType != null\"> AND cert.cert_type = #{certType}</if>"
            + "</where>";

    @Select("SELECT " + COLUMNS + " FROM t_cleaner_certificate WHERE id = #{id}")
    CertificateRow findById(@Param("id") long id);

    @Select("SELECT " + ADMIN_COLUMNS + " " + ADMIN_FROM + " WHERE cert.id = #{id}")
    CertificateRow findAdminById(@Param("id") long id);

    @Select("SELECT " + COLUMNS + " FROM t_cleaner_certificate WHERE id = #{id} FOR UPDATE")
    CertificateRow lockById(@Param("id") long id);

    @Select("SELECT " + COLUMNS + " FROM t_cleaner_certificate WHERE cleaner_id = #{cleanerId} "
            + "ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<CertificateRow> listByCleaner(@Param("cleanerId") long cleanerId,
                                       @Param("limit") int limit,
                                       @Param("offset") int offset);

    @Select("SELECT COUNT(*) FROM t_cleaner_certificate WHERE cleaner_id = #{cleanerId}")
    long countByCleaner(@Param("cleanerId") long cleanerId);

    @Select("<script>SELECT " + ADMIN_COLUMNS + " " + ADMIN_FROM + ADMIN_FILTER
            + " ORDER BY cert.id DESC LIMIT #{limit} OFFSET #{offset}</script>")
    List<CertificateRow> listAdmin(@Param("reviewStatus") String reviewStatus,
                                   @Param("cleanerId") Long cleanerId,
                                   @Param("certType") String certType,
                                   @Param("limit") int limit,
                                   @Param("offset") int offset);

    @Select("<script>SELECT COUNT(*) " + ADMIN_FROM + ADMIN_FILTER + "</script>")
    long countAdmin(@Param("reviewStatus") String reviewStatus,
                    @Param("cleanerId") Long cleanerId,
                    @Param("certType") String certType);

    @Insert("INSERT INTO t_cleaner_certificate (cleaner_id, cert_type, cert_no, issuing_authority, "
            + "valid_from, valid_until, file_path, file_name, content_type, size_bytes, file_hash, "
            + "review_status, reviewed_by, reviewed_at, reject_reason, row_version, created_at, updated_at) "
            + "VALUES (#{cleanerId}, #{certType}, #{certNo}, #{issuingAuthority,jdbcType=VARCHAR}, "
            + "#{validFrom,jdbcType=DATE}, #{validUntil,jdbcType=DATE}, #{filePath}, #{fileName}, "
            + "#{contentType}, #{sizeBytes}, #{fileHash}, #{reviewStatus}, #{reviewedBy,jdbcType=BIGINT}, "
            + "#{reviewedAt,jdbcType=TIMESTAMP}, #{rejectReason,jdbcType=VARCHAR}, #{rowVersion}, "
            + "#{createdAt}, #{updatedAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(CertificateRow row);

    @Select("SELECT cert_type, review_status, valid_until FROM t_cleaner_certificate "
            + "WHERE cleaner_id = #{cleanerId}")
    List<CertificateRow> listQualificationCerts(@Param("cleanerId") long cleanerId);

    @Update("UPDATE t_cleaner_certificate SET review_status = #{reviewStatus}, reviewed_by = #{reviewedBy}, "
            + "reviewed_at = #{reviewedAt}, reject_reason = #{rejectReason,jdbcType=VARCHAR}, "
            + "row_version = row_version + 1, updated_at = #{updatedAt} "
            + "WHERE id = #{id} AND row_version = #{expectedVersion}")
    int review(@Param("id") long id,
               @Param("reviewStatus") String reviewStatus,
               @Param("reviewedBy") long reviewedBy,
               @Param("reviewedAt") LocalDateTime reviewedAt,
               @Param("rejectReason") String rejectReason,
               @Param("expectedVersion") int expectedVersion,
               @Param("updatedAt") LocalDateTime updatedAt);

    String CLEANER_COLUMNS = "user_id, display_name, enabled, commute_minutes, schedule_version, "
            + "qualification_status, health_cert_valid_until, qualification_reviewed_at, created_at, updated_at";

    @Select("SELECT " + CLEANER_COLUMNS + " FROM t_cleaner WHERE user_id = #{id}")
    CleanerAccountRow findCleaner(@Param("id") long id);

    @Select("SELECT " + CLEANER_COLUMNS + " FROM t_cleaner WHERE user_id = #{id} FOR UPDATE")
    CleanerAccountRow lockCleaner(@Param("id") long id);

    @Select("SELECT c.user_id AS cleaner_id, c.display_name, c.enabled, c.qualification_status, "
            + "c.health_cert_valid_until, c.qualification_reviewed_at, c.updated_at, "
            + "(SELECT COUNT(*) FROM t_cleaner_certificate cert WHERE cert.cleaner_id = c.user_id "
            + "AND cert.review_status = 'PENDING') AS pending_certificate_count, "
            + "(SELECT COUNT(*) FROM t_cleaner_certificate cert WHERE cert.cleaner_id = c.user_id "
            + "AND cert.review_status = 'APPROVED') AS approved_certificate_count "
            + "FROM t_cleaner c WHERE c.user_id = #{id}")
    CleanerQualificationRow findQualification(@Param("id") long id);

    @Update("UPDATE t_cleaner SET qualification_status = #{status}, "
            + "health_cert_valid_until = #{healthCertValidUntil,jdbcType=DATE}, "
            + "qualification_reviewed_at = #{reviewedAt}, updated_at = #{updatedAt} "
            + "WHERE user_id = #{cleanerId}")
    int updateQualification(@Param("cleanerId") long cleanerId,
                            @Param("status") String status,
                            @Param("healthCertValidUntil") LocalDate healthCertValidUntil,
                            @Param("reviewedAt") LocalDateTime reviewedAt,
                            @Param("updatedAt") LocalDateTime updatedAt);

    @Select("SELECT user_id FROM t_cleaner WHERE qualification_status = 'APPROVED' "
            + "AND health_cert_valid_until IS NOT NULL AND health_cert_valid_until < #{today} "
            + "ORDER BY user_id ASC")
    List<Long> findExpiredApprovedCleanerIds(@Param("today") LocalDate today);
}

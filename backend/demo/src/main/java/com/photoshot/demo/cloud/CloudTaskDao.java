package com.photoshot.demo.cloud;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

/** 云端生成任务与删除审计访问层。 */
@Repository
@RequiredArgsConstructor
public class CloudTaskDao {

    public record CloudTaskRow(
            long id,
            String taskNo,
            long userId,
            String capability,
            String modelTier,
            int status,
            String authScope,
            LocalDateTime authorizedAt,
            String prompt,
            String paramsJson,
            String modelName,
            String inputBucket,
            String inputFingerprint,
            String inputObjectKey,
            LocalDateTime inputUploadedAt,
            boolean inputDeleted,
            LocalDateTime inputDeletedAt,
            String resultBucket,
            String resultObjectKey,
            String resultFingerprint,
            String resultContentType,
            Long resultSize,
            LocalDateTime resultExpiresAt,
            boolean resultDeleted,
            LocalDateTime resultDeletedAt,
            LocalDateTime resultReturnedAt,
            LocalDateTime resultAckAt,
            String errorCode,
            String errorMessage,
            int retryCount,
            Integer costMs,
            String quotaFlowNo,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    private static final String COLUMNS = "id, task_no, user_id, capability, model_tier, status, auth_scope, "
            + "authorized_at, prompt, params_json, model_name, input_bucket, input_fingerprint, input_object_key, "
            + "input_uploaded_at, input_deleted, input_deleted_at, result_bucket, result_object_key, "
            + "result_fingerprint, result_content_type, result_size, result_expires_at, result_deleted, "
            + "result_deleted_at, result_returned_at, result_ack_at, error_code, error_message, retry_count, "
            + "cost_ms, quota_flow_no, created_at, updated_at";

    private static final RowMapper<CloudTaskRow> MAPPER = (rs, rowNum) -> new CloudTaskRow(
            rs.getLong("id"),
            rs.getString("task_no"),
            rs.getLong("user_id"),
            rs.getString("capability"),
            rs.getString("model_tier"),
            rs.getInt("status"),
            rs.getString("auth_scope"),
            time(rs, "authorized_at"),
            rs.getString("prompt"),
            rs.getString("params_json"),
            rs.getString("model_name"),
            rs.getString("input_bucket"),
            rs.getString("input_fingerprint"),
            rs.getString("input_object_key"),
            time(rs, "input_uploaded_at"),
            rs.getInt("input_deleted") == 1,
            time(rs, "input_deleted_at"),
            rs.getString("result_bucket"),
            rs.getString("result_object_key"),
            rs.getString("result_fingerprint"),
            rs.getString("result_content_type"),
            nullableLong(rs, "result_size"),
            time(rs, "result_expires_at"),
            rs.getInt("result_deleted") == 1,
            time(rs, "result_deleted_at"),
            time(rs, "result_returned_at"),
            time(rs, "result_ack_at"),
            rs.getString("error_code"),
            rs.getString("error_message"),
            rs.getInt("retry_count"),
            nullableInt(rs, "cost_ms"),
            rs.getString("quota_flow_no"),
            time(rs, "created_at"),
            time(rs, "updated_at")
    );

    private final JdbcTemplate jdbc;

    public void insert(String taskNo, long userId, String capability, String modelTier, String authScope,
                       LocalDateTime authorizedAt, String prompt, String paramsJson, String modelName,
                       String quotaFlowNo, LocalDateTime now) {
        jdbc.update("INSERT INTO app_cloud_task (task_no, user_id, capability, model_tier, status, auth_scope, "
                        + "authorized_at, prompt, params_json, model_name, quota_flow_no, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?)",
                taskNo, userId, capability, modelTier, authScope, authorizedAt, prompt, paramsJson, modelName,
                quotaFlowNo, now, now);
    }

    public CloudTaskRow findByTaskNo(String taskNo) {
        List<CloudTaskRow> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM app_cloud_task WHERE task_no = ?", MAPPER, taskNo);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public CloudTaskRow findByTaskNoAndUser(String taskNo, long userId) {
        List<CloudTaskRow> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM app_cloud_task WHERE task_no = ? AND user_id = ?",
                MAPPER, taskNo, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<CloudTaskRow> listByUser(long userId, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM app_cloud_task WHERE user_id = ? "
                + "ORDER BY created_at DESC, id DESC LIMIT ?", MAPPER, userId, Math.max(1, Math.min(limit, 100)));
    }

    public int countActiveByUser(long userId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM app_cloud_task WHERE user_id = ? "
                + "AND status IN (0, 1)", Integer.class, userId);
        return count == null ? 0 : count;
    }

    public boolean markProcessing(String taskNo, LocalDateTime now) {
        return jdbc.update("UPDATE app_cloud_task SET status = 1, updated_at = ? WHERE task_no = ? AND status = 0",
                now, taskNo) > 0;
    }

    public void markInputUploaded(String taskNo, String bucket, String objectKey, String fingerprint,
                                  LocalDateTime now) {
        jdbc.update("UPDATE app_cloud_task SET input_bucket = ?, input_object_key = ?, input_uploaded_at = ?, "
                        + "input_fingerprint = ?, updated_at = ? WHERE task_no = ?",
                bucket, objectKey, now, fingerprint, now, taskNo);
    }

    public boolean markSuccess(String taskNo, String resultBucket, String resultKey, String resultFingerprint,
                               String contentType, long resultSize, LocalDateTime expiresAt, int costMs,
                               String modelName, LocalDateTime now) {
        return jdbc.update("UPDATE app_cloud_task SET status = 2, result_bucket = ?, result_object_key = ?, "
                        + "result_fingerprint = ?, result_content_type = ?, result_size = ?, result_expires_at = ?, "
                        + "result_returned_at = ?, cost_ms = ?, model_name = ?, error_code = NULL, error_message = NULL, "
                        + "updated_at = ? WHERE task_no = ? AND status = 1",
                resultBucket, resultKey, resultFingerprint, contentType, resultSize, expiresAt, now, costMs,
                modelName, now, taskNo) > 0;
    }

    public boolean markFailed(String taskNo, String errorCode, String errorMessage, int retryCount, int costMs,
                              LocalDateTime now) {
        return jdbc.update("UPDATE app_cloud_task SET status = 3, error_code = ?, error_message = ?, "
                        + "retry_count = ?, cost_ms = ?, updated_at = ? WHERE task_no = ? AND status IN (0, 1)",
                errorCode, truncate(errorMessage, 300), retryCount, costMs, now, taskNo) > 0;
    }

    public void incrementRetry(String taskNo, LocalDateTime now) {
        jdbc.update("UPDATE app_cloud_task SET retry_count = retry_count + 1, updated_at = ? WHERE task_no = ?",
                now, taskNo);
    }

    public boolean markCancelled(String taskNo, long userId, int costMs, LocalDateTime now) {
        return jdbc.update("UPDATE app_cloud_task SET status = 4, cost_ms = ?, updated_at = ? "
                        + "WHERE task_no = ? AND user_id = ? AND status IN (0, 1)",
                costMs, now, taskNo, userId) > 0;
    }

    public void markInputDeleted(String taskNo, LocalDateTime now) {
        jdbc.update("UPDATE app_cloud_task SET input_deleted = 1, input_deleted_at = ?, input_object_key = NULL, "
                + "updated_at = ? WHERE task_no = ?", now, now, taskNo);
    }

    public void markResultDeleted(String taskNo, LocalDateTime now) {
        jdbc.update("UPDATE app_cloud_task SET result_deleted = 1, result_deleted_at = ?, result_object_key = NULL, "
                + "updated_at = ? WHERE task_no = ?", now, now, taskNo);
    }

    public List<CloudTaskRow> listExpiredResults(LocalDateTime now, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM app_cloud_task WHERE result_object_key IS NOT NULL "
                        + "AND result_deleted = 0 AND result_expires_at IS NOT NULL AND result_expires_at <= ? "
                        + "ORDER BY result_expires_at ASC LIMIT ?",
                MAPPER, now, Math.max(1, Math.min(limit, 500)));
    }

    public List<CloudTaskRow> listPendingInputDeletions(int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM app_cloud_task WHERE input_object_key IS NOT NULL "
                        + "AND status IN (2, 3, 4) ORDER BY updated_at ASC LIMIT ?",
                MAPPER, Math.max(1, Math.min(limit, 500)));
    }

    public List<CloudTaskRow> listStaleActive(LocalDateTime cutoff, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM app_cloud_task WHERE status IN (0, 1) "
                        + "AND created_at <= ? ORDER BY created_at ASC LIMIT ?",
                MAPPER, cutoff, Math.max(1, Math.min(limit, 500)));
    }

    public void insertDeletionAudit(String taskNo, String objectKind, String objectKey, String fingerprint,
                                    LocalDateTime deletedAt, String deleteMode, String operator, String auditHash) {
        jdbc.update("INSERT INTO app_deletion_audit (task_no, object_kind, object_key, file_fingerprint, "
                        + "deleted_at, delete_mode, operator, audit_hash, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                taskNo, objectKind, objectKey, fingerprint, deletedAt, deleteMode, operator, auditHash, deletedAt);
    }

    private static LocalDateTime time(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column) == null ? null : rs.getTimestamp(column).toLocalDateTime();
    }

    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}

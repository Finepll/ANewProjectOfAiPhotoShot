package com.photoshot.demo.oss;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.List;

/**
 * OSS 对象留痕 DAO。每次上传先写 OSS，再写本表；Service 负责在留痕失败时删除 OSS 对象。
 */
@Repository
@RequiredArgsConstructor
public class OssObjectDao {

    private static final String SELECT_COLUMNS = "id, bucket, object_key, file_url, original_name, content_type, "
            + "file_size, file_hash, etag, category, biz_type, biz_id, visibility, uploader_type, uploader_id, "
            + "created_at";

    private static final RowMapper<OssObjectRow> MAPPER = (rs, rowNum) -> new OssObjectRow(
            rs.getLong("id"),
            rs.getString("bucket"),
            rs.getString("object_key"),
            rs.getString("file_url"),
            rs.getString("original_name"),
            rs.getString("content_type"),
            rs.getLong("file_size"),
            rs.getString("file_hash"),
            rs.getString("etag"),
            rs.getString("category"),
            rs.getString("biz_type"),
            rs.getString("biz_id"),
            rs.getString("visibility"),
            rs.getString("uploader_type"),
            rs.getLong("uploader_id"),
            rs.getTimestamp("created_at").toLocalDateTime()
    );

    private final JdbcTemplate jdbc;

    public long insert(String bucket, String objectKey, String fileUrl, String originalName, String contentType,
                       long fileSize, String fileHash, String etag, String category, String bizType, String bizId,
                       String visibility, String uploaderType, long uploaderId) {
        String sql = "INSERT INTO app_oss_object "
                + "(bucket, object_key, file_url, original_name, content_type, file_size, file_hash, etag, category, "
                + "biz_type, biz_id, visibility, uploader_type, uploader_id, created_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, bucket);
            statement.setString(2, objectKey);
            statement.setString(3, fileUrl);
            statement.setString(4, originalName);
            statement.setString(5, contentType);
            statement.setLong(6, fileSize);
            statement.setString(7, fileHash);
            statement.setString(8, etag);
            statement.setString(9, category);
            statement.setString(10, bizType);
            statement.setString(11, bizId);
            statement.setString(12, visibility);
            statement.setString(13, uploaderType);
            statement.setLong(14, uploaderId);
            statement.setObject(15, LocalDateTime.now());
            return statement;
        }, keyHolder);
        Number generatedKey = keyHolder.getKey();
        if (generatedKey == null) {
            throw new IllegalStateException("OSS 留痕记录未返回主键");
        }
        return generatedKey.longValue();
    }

    public List<OssObjectRow> list(String category, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        if (category == null || category.isBlank()) {
            return jdbc.query("SELECT " + SELECT_COLUMNS + " FROM app_oss_object ORDER BY id DESC LIMIT ?",
                    MAPPER, safeLimit);
        }
        return jdbc.query("SELECT " + SELECT_COLUMNS + " FROM app_oss_object WHERE category = ? "
                + "ORDER BY id DESC LIMIT ?", MAPPER, category, safeLimit);
    }

    /** 按对象键取最新一条留痕，供模板封面 / 贴纸等目录项解析真实 URL。 */
    public Optional<OssObjectRow> findByObjectKey(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            return Optional.empty();
        }
        List<OssObjectRow> rows = jdbc.query("SELECT " + SELECT_COLUMNS + " FROM app_oss_object "
                + "WHERE object_key = ? ORDER BY id DESC LIMIT 1", MAPPER, objectKey.trim());
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** 将已留痕对象关联到业务记录，URL 不回写、不伪造。 */
    public int linkBusiness(String objectKey, String bizType, String bizId) {
        return jdbc.update("UPDATE app_oss_object SET biz_type = ?, biz_id = ? WHERE object_key = ?",
                bizType == null ? "" : bizType, bizId == null ? "" : bizId, objectKey == null ? "" : objectKey.trim());
    }

    public record OssObjectRow(
            long id,
            String bucket,
            String objectKey,
            String fileUrl,
            String originalName,
            String contentType,
            long fileSize,
            String fileHash,
            String etag,
            String category,
            String bizType,
            String bizId,
            String visibility,
            String uploaderType,
            long uploaderId,
            LocalDateTime createdAt
    ) {
    }
}

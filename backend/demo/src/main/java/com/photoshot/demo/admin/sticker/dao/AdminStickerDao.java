package com.photoshot.demo.admin.sticker.dao;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 单张图像贴纸管理端 DAO（F-ADM-01）。 */
@Repository
@RequiredArgsConstructor
public class AdminStickerDao {

    private static final String COLUMNS = "sticker_code, sticker_name, object_key, image_url, sort_no, "
            + "status, updated_by, updated_at";

    private static final RowMapper<StickerRecord> MAPPER = (rs, rowNum) -> new StickerRecord(
            rs.getString("sticker_code"),
            rs.getString("sticker_name"),
            rs.getString("object_key"),
            rs.getString("image_url"),
            rs.getInt("sort_no"),
            rs.getInt("status"),
            rs.getString("updated_by"),
            rs.getTimestamp("updated_at") == null ? null : rs.getTimestamp("updated_at").toLocalDateTime()
    );

    private final JdbcTemplate jdbc;

    public record StickerRecord(
            String code,
            String name,
            String objectKey,
            String imageUrl,
            int sortNo,
            int status,
            String updatedBy,
            LocalDateTime updatedAt
    ) {
    }

    public List<StickerRecord> listAll() {
        return jdbc.query("SELECT " + COLUMNS + " FROM app_sticker_item ORDER BY sort_no, id", MAPPER);
    }

    public Optional<StickerRecord> findByCode(String code) {
        List<StickerRecord> rows = jdbc.query("SELECT " + COLUMNS
                + " FROM app_sticker_item WHERE sticker_code = ?", MAPPER, code);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public boolean codeExists(String code) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(1) FROM app_sticker_item WHERE sticker_code = ?", Integer.class, code);
        return count != null && count > 0;
    }

    public List<String> listCodes() {
        return jdbc.queryForList("SELECT sticker_code FROM app_sticker_item", String.class);
    }

    public int insert(StickerRecord row, String operator, LocalDateTime now) {
        return jdbc.update("INSERT INTO app_sticker_item "
                        + "(sticker_code, sticker_name, object_key, image_url, sort_no, status, "
                        + "updated_by, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                row.code(), row.name(), row.objectKey(), row.imageUrl(), row.sortNo(), row.status(),
                operator, now, now);
    }

    public int update(StickerRecord row, String operator, LocalDateTime now) {
        return jdbc.update("UPDATE app_sticker_item SET sticker_name = ?, object_key = ?, image_url = ?, "
                        + "sort_no = ?, status = ?, updated_by = ?, updated_at = ? WHERE sticker_code = ?",
                row.name(), row.objectKey(), row.imageUrl(), row.sortNo(), row.status(), operator, now,
                row.code());
    }

    public int updateStatus(String code, int status, String operator, LocalDateTime now) {
        return jdbc.update("UPDATE app_sticker_item SET status = ?, updated_by = ?, updated_at = ? "
                + "WHERE sticker_code = ?", status, operator, now, code);
    }

    public int deleteByCode(String code) {
        return jdbc.update("DELETE FROM app_sticker_item WHERE sticker_code = ?", code);
    }
}

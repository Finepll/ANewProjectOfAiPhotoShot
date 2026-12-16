package com.photoshot.demo.admin.template.dao;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 背景模板管理端写操作 DAO（F-ADM-01）。 */
@Repository
@RequiredArgsConstructor
public class AdminTemplateDao {

    private static final String COLUMNS = "template_code, template_name, category, scene_desc, tags, "
            + "bundle_version, bundle_size_mb, preview_key, copyright_source, spec_text, asset_desc, "
            + "support_blur, support_stylize, cover_tone, referenced_count, sort_no, status, updated_by, "
            + "created_at, updated_at";

    private static final RowMapper<TemplateRecord> MAPPER = (rs, rowNum) -> new TemplateRecord(
            rs.getString("template_code"),
            rs.getString("template_name"),
            rs.getString("category"),
            rs.getString("scene_desc"),
            rs.getString("tags"),
            rs.getString("bundle_version"),
            rs.getBigDecimal("bundle_size_mb"),
            rs.getString("preview_key"),
            rs.getString("copyright_source"),
            rs.getString("spec_text"),
            rs.getString("asset_desc"),
            rs.getInt("support_blur"),
            rs.getInt("support_stylize"),
            rs.getInt("cover_tone"),
            rs.getInt("referenced_count"),
            rs.getInt("sort_no"),
            rs.getInt("status"),
            rs.getString("updated_by"),
            rs.getTimestamp("updated_at") == null ? null : rs.getTimestamp("updated_at").toLocalDateTime()
    );

    private final JdbcTemplate jdbc;

    public record TemplateRecord(
            String code,
            String name,
            String category,
            String sceneDesc,
            String tags,
            String bundleVersion,
            BigDecimal bundleSizeMb,
            String previewKey,
            String copyrightSource,
            String specText,
            String assetDesc,
            int supportBlur,
            int supportStylize,
            int coverTone,
            int referencedCount,
            int sortNo,
            int status,
            String updatedBy,
            LocalDateTime updatedAt
    ) {
    }

    public List<TemplateRecord> listAll() {
        return jdbc.query("SELECT " + COLUMNS + " FROM app_studio_template ORDER BY sort_no, id", MAPPER);
    }

    public Optional<TemplateRecord> findByCode(String code) {
        List<TemplateRecord> rows = jdbc.query("SELECT " + COLUMNS
                + " FROM app_studio_template WHERE template_code = ?", MAPPER, code);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public boolean codeExists(String code) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(1) FROM app_studio_template WHERE template_code = ?", Integer.class, code);
        return count != null && count > 0;
    }

    public List<String> listCodes() {
        return jdbc.queryForList("SELECT template_code FROM app_studio_template", String.class);
    }

    public int insert(TemplateRecord row, String operator, LocalDateTime now) {
        return jdbc.update("INSERT INTO app_studio_template "
                        + "(template_code, template_name, category, scene_desc, tags, bundle_version, bundle_size_mb, "
                        + "preview_key, copyright_source, spec_text, asset_desc, support_blur, support_stylize, "
                        + "cover_tone, referenced_count, sort_no, status, updated_by, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?)",
                row.code(), row.name(), row.category(), row.sceneDesc(), row.tags(), row.bundleVersion(),
                row.bundleSizeMb(), row.previewKey(), row.copyrightSource(), row.specText(), row.assetDesc(),
                row.supportBlur(), row.supportStylize(), row.coverTone(), row.sortNo(), row.status(),
                operator, now, now);
    }

    public int update(TemplateRecord row, String operator, LocalDateTime now) {
        return jdbc.update("UPDATE app_studio_template SET template_name = ?, category = ?, scene_desc = ?, "
                        + "tags = ?, bundle_version = ?, bundle_size_mb = ?, preview_key = ?, copyright_source = ?, "
                        + "spec_text = ?, asset_desc = ?, support_blur = ?, support_stylize = ?, cover_tone = ?, "
                        + "sort_no = ?, status = ?, updated_by = ?, updated_at = ? WHERE template_code = ?",
                row.name(), row.category(), row.sceneDesc(), row.tags(), row.bundleVersion(), row.bundleSizeMb(),
                row.previewKey(), row.copyrightSource(), row.specText(), row.assetDesc(), row.supportBlur(),
                row.supportStylize(), row.coverTone(), row.sortNo(), row.status(), operator, now, row.code());
    }

    public int updateStatus(String code, int status, String operator, LocalDateTime now) {
        return jdbc.update("UPDATE app_studio_template SET status = ?, updated_by = ?, updated_at = ? "
                + "WHERE template_code = ?", status, operator, now, code);
    }

    public int deleteByCode(String code) {
        return jdbc.update("DELETE FROM app_studio_template WHERE template_code = ?", code);
    }
}

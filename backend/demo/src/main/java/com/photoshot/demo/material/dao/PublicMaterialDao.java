package com.photoshot.demo.material.dao;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

/** 小程序公开素材目录读取（F-SRV-02）。只读取已上架且不含用户数据的模板与贴纸。 */
@Repository
@RequiredArgsConstructor
public class PublicMaterialDao {

    private static final RowMapper<PublicTemplate> TEMPLATE_MAPPER = (rs, rowNum) -> new PublicTemplate(
            rs.getString("template_code"),
            rs.getString("template_name"),
            rs.getString("category"),
            rs.getString("scene_desc"),
            rs.getString("tags"),
            rs.getBigDecimal("bundle_size_mb"),
            rs.getString("preview_key"),
            rs.getString("preview_url"),
            rs.getInt("sort_no"),
            rs.getInt("cover_tone"),
            rs.getInt("support_blur"),
            rs.getInt("support_stylize"),
            rs.getTimestamp("updated_at") == null ? null : rs.getTimestamp("updated_at").toLocalDateTime()
    );

    private static final RowMapper<PublicSticker> STICKER_MAPPER = (rs, rowNum) -> new PublicSticker(
            rs.getString("sticker_code"),
            rs.getString("sticker_name"),
            rs.getString("object_key"),
            rs.getString("image_url"),
            rs.getInt("sort_no"),
            rs.getTimestamp("updated_at") == null ? null : rs.getTimestamp("updated_at").toLocalDateTime()
    );

    private final JdbcTemplate jdbc;

    public record PublicTemplate(
            String code,
            String name,
            String category,
            String sceneDesc,
            String tags,
            BigDecimal sizeMb,
            String previewKey,
            String previewUrl,
            int sortNo,
            int coverTone,
            int supportBlur,
            int supportStylize,
            java.time.LocalDateTime updatedAt
    ) {
    }

    public record PublicSticker(
            String code,
            String name,
            String objectKey,
            String imageUrl,
            int sortNo,
            java.time.LocalDateTime updatedAt
    ) {
    }

    public List<PublicTemplate> listActiveTemplates() {
        return jdbc.query("SELECT t.template_code, t.template_name, t.category, t.scene_desc, t.tags, "
                        + "t.bundle_size_mb, t.preview_key, COALESCE(o.file_url, '') AS preview_url, "
                        + "t.sort_no, t.cover_tone, t.support_blur, t.support_stylize, t.updated_at "
                        + "FROM app_studio_template t "
                        + "LEFT JOIN app_oss_object o ON o.id = (SELECT MAX(o2.id) FROM app_oss_object o2 "
                        + "WHERE o2.object_key = t.preview_key) "
                        + "WHERE t.status = 1 ORDER BY t.sort_no, t.id",
                TEMPLATE_MAPPER);
    }

    public List<PublicSticker> listActiveStickers() {
        return jdbc.query("SELECT s.sticker_code, s.sticker_name, s.object_key, "
                        + "COALESCE(o.file_url, s.image_url) AS image_url, s.sort_no, s.updated_at "
                        + "FROM app_sticker_item s "
                        + "LEFT JOIN app_oss_object o ON o.id = (SELECT MAX(o2.id) FROM app_oss_object o2 "
                        + "WHERE o2.object_key = s.object_key) "
                        + "WHERE s.status = 1 ORDER BY s.sort_no, s.id",
                STICKER_MAPPER);
    }
}

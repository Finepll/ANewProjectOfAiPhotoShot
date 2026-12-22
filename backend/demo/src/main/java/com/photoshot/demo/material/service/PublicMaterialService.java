package com.photoshot.demo.material.service;

import com.photoshot.demo.material.dao.PublicMaterialDao;
import com.photoshot.demo.material.dao.PublicMaterialDao.PublicSticker;
import com.photoshot.demo.material.dao.PublicMaterialDao.PublicTemplate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 小程序公开素材目录服务。
 *
 * <p>manifest 每次按数据库实时生成，只返回 status=1 的模板与贴纸，并按 sort_no 排序。
 * 模板封面和贴纸图片 URL 均来自 app_oss_object 留痕字段，不在客户端写死 OSS 地址。</p>
 */
@Service
@RequiredArgsConstructor
public class PublicMaterialService {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PublicMaterialDao dao;

    public Map<String, Object> manifest() {
        List<PublicTemplate> templates = dao.listActiveTemplates();
        List<PublicSticker> stickers = dao.listActiveStickers();

        List<Map<String, Object>> templateViews = templates.stream().map(t -> map(
                "id", t.code(),
                "templateCode", t.code(),
                "name", t.name(),
                "category", t.category(),
                "sceneDesc", t.sceneDesc(),
                "scene", t.sceneDesc(),
                "tags", splitTags(t.tags()),
                "sizeMb", t.sizeMb(),
                "previewKey", t.previewKey(),
                "previewUrl", t.previewUrl(),
                "coverUrl", t.previewUrl(),
                "sortNo", t.sortNo(),
                "sort", t.sortNo(),
                "coverTone", t.coverTone(),
                "supportBlur", t.supportBlur() == 1,
                "supportStylize", t.supportStylize() == 1,
                "status", true,
                "updatedAt", t.updatedAt() == null ? null : TIME_FORMAT.format(t.updatedAt())
        )).toList();

        List<Map<String, Object>> stickerViews = stickers.stream().map(s -> map(
                "id", s.code(),
                "stickerCode", s.code(),
                "name", s.name(),
                "objectKey", s.objectKey(),
                "imageUrl", s.imageUrl(),
                "url", s.imageUrl(),
                "sortNo", s.sortNo(),
                "sort", s.sortNo(),
                "status", true,
                "updatedAt", s.updatedAt() == null ? null : TIME_FORMAT.format(s.updatedAt())
        )).toList();

        return map(
                "version", "live",
                "generatedAt", TIME_FORMAT.format(LocalDateTime.now()),
                "templates", templateViews,
                "stickers", stickerViews
        );
    }

    private static List<String> splitTags(String value) {
        if (!StringUtils.hasText(value)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String item : value.split(",")) {
            String tag = item.trim();
            if (!tag.isEmpty()) {
                result.add(tag);
            }
        }
        return result;
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return map;
    }
}

package com.photoshot.demo;

import com.photoshot.demo.support.ApiTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 素材上传闭环集成测试：
 * 后台模板 / 单张贴纸写接口 → app_oss_object 留痕解析 URL → 公开 manifest 按上下架状态下发。
 */
class AdminMaterialApiTest extends ApiTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void template_crud_requires_oss_trace_and_drives_public_manifest() {
        String token = superAdminToken();
        String objectKey = "materials/templates/it-cover-template.jpg";
        String fileUrl = "https://oss.example.test/" + objectKey;
        insertOssTrace(objectKey, fileUrl, "BACKGROUND");

        // 未留痕的封面不能直接保存
        ApiResponse untraced = post("/api/admin/templates", token,
                templateBody("TPL-9001", "未留痕封面", "实景影棚",
                        "materials/templates/not-uploaded.jpg", "自有设计", true, true, true));
        assertThat(untraced.code()).isEqualTo(10001);
        assertThat(untraced.message()).contains("留痕");

        // 版权来源待补充时禁止上架
        ApiResponse pendingCopyright = post("/api/admin/templates", token,
                templateBody("TPL-9001", "版权待补充", "实景影棚", objectKey, "待补充", true, true, true));
        assertThat(pendingCopyright.code()).isEqualTo(10001);
        assertThat(pendingCopyright.message()).contains("版权");

        // 新增模板：URL 从留痕记录解析
        ApiResponse created = post("/api/admin/templates", token,
                templateBody("TPL-9001", "集成测试影棚", "实景影棚", objectKey, "自有设计", true, true, true));
        assertThat(created.code()).isZero();
        assertThat(created.data().path("id").asText()).isEqualTo("TPL-9001");
        assertThat(created.data().path("previewKey").asText()).isEqualTo(objectKey);
        assertThat(created.data().path("previewUrl").asText()).isEqualTo(fileUrl);
        assertThat(created.data().path("status").asBoolean()).isTrue();

        // 后台刷新可见（GET 接口返回真实封面 URL）
        JsonNode adminTemplates = get("/api/admin/templates", token).data().path("templates");
        JsonNode adminTemplate = findById(adminTemplates, "TPL-9001");
        assertThat(adminTemplate).isNotNull();
        assertThat(adminTemplate.path("previewUrl").asText()).isEqualTo(fileUrl);
        assertThat(adminTemplate.path("coverUrl").asText()).isEqualTo(fileUrl);

        // 小程序公开 manifest 无需登录，且返回已上架模板与封面 URL
        ApiResponse manifest = get("/api/materials/manifest", null);
        assertThat(manifest.code()).isZero();
        JsonNode publicTemplate = findById(manifest.data().path("templates"), "TPL-9001");
        assertThat(publicTemplate).isNotNull();
        assertThat(publicTemplate.path("id").asText()).isEqualTo("TPL-9001");
        assertThat(publicTemplate.path("previewUrl").asText()).isEqualTo(fileUrl);
        assertThat(publicTemplate.path("sortNo").asInt()).isEqualTo(7);

        // 编辑为证件照：强制关闭虚化与风格化
        ApiResponse updated = put("/api/admin/templates/TPL-9001", token,
                templateBody("", "集成测试证件照", "证件照", objectKey, "自有设计", true, true, true));
        assertThat(updated.code()).isZero();
        assertThat(updated.data().path("name").asText()).isEqualTo("集成测试证件照");
        assertThat(updated.data().path("supportBlur").asBoolean()).isFalse();
        assertThat(updated.data().path("supportStylize").asBoolean()).isFalse();

        // 下架后公开 manifest 不可见，后台仍可见
        ApiResponse off = put("/api/admin/templates/TPL-9001/status", token,
                Map.of("status", 0, "reason", "集成测试下架"));
        assertThat(off.code()).isZero();
        assertThat(off.data().path("status").asBoolean()).isFalse();
        assertThat(findById(get("/api/materials/manifest", null).data().path("templates"), "TPL-9001"))
                .isNull();
        assertThat(findById(get("/api/admin/templates", token).data().path("templates"), "TPL-9001"))
                .isNotNull();

        // 重新上架后恢复
        ApiResponse on = put("/api/admin/templates/TPL-9001/status", token,
                Map.of("status", 1, "reason", "集成测试上架"));
        assertThat(on.code()).isZero();
        assertThat(findById(get("/api/materials/manifest", null).data().path("templates"), "TPL-9001"))
                .isNotNull();

        // 有历史引用的模板禁止物理删除，只能下架
        jdbc.update("UPDATE app_studio_template SET referenced_count = 2 WHERE template_code = ?", "TPL-9001");
        ApiResponse referencedDelete = delete("/api/admin/templates/TPL-9001?reason=it-test", token);
        assertThat(referencedDelete.code()).isEqualTo(10001);
        assertThat(referencedDelete.message()).contains("只能下架");

        // 清除引用后可删除，公开 manifest 同步消失
        jdbc.update("UPDATE app_studio_template SET referenced_count = 0 WHERE template_code = ?", "TPL-9001");
        ApiResponse deleted = delete("/api/admin/templates/TPL-9001?reason=it-test", token);
        assertThat(deleted.code()).isZero();
        assertThat(findById(get("/api/admin/templates", token).data().path("templates"), "TPL-9001"))
                .isNull();

        Set<String> actions = operationActions(token);
        assertThat(actions).contains("TEMPLATE_CREATE", "TEMPLATE_UPDATE",
                "TEMPLATE_OFF", "TEMPLATE_ON", "TEMPLATE_DELETE");
    }

    @Test
    void sticker_item_crud_resolves_url_and_controls_public_manifest() {
        String token = superAdminToken();
        String objectKey = "materials/stickers/it-sticker-90.png";
        String fileUrl = "https://oss.example.test/" + objectKey;
        insertOssTrace(objectKey, fileUrl, "STICKER");

        // 未留痕的贴纸图片不能保存
        ApiResponse untraced = post("/api/admin/stickers", token,
                stickerBody("SK-90", "未留痕贴纸", "materials/stickers/not-uploaded.png", 3, true));
        assertThat(untraced.code()).isEqualTo(10001);
        assertThat(untraced.message()).contains("留痕");

        // 新增贴纸：image_url 不接受前端手填，而由 object_key 查留痕记录得到
        ApiResponse created = post("/api/admin/stickers", token,
                stickerBody("SK-90", "集成测试贴纸", objectKey, 3, true));
        assertThat(created.code()).isZero();
        assertThat(created.data().path("id").asText()).isEqualTo("SK-90");
        assertThat(created.data().path("objectKey").asText()).isEqualTo(objectKey);
        assertThat(created.data().path("imageUrl").asText()).isEqualTo(fileUrl);
        assertThat(created.data().path("status").asBoolean()).isTrue();

        // 后台单张贴纸明细可见
        JsonNode adminItems = get("/api/admin/templates", token).data().path("stickerItems");
        JsonNode adminItem = findById(adminItems, "SK-90");
        assertThat(adminItem).isNotNull();
        assertThat(adminItem.path("imageUrl").asText()).isEqualTo(fileUrl);
        assertThat(adminItem.path("sort").asInt()).isEqualTo(3);

        // 公开 manifest 返回已上架贴纸
        JsonNode publicSticker = findById(get("/api/materials/manifest", null).data().path("stickers"), "SK-90");
        assertThat(publicSticker).isNotNull();
        assertThat(publicSticker.path("imageUrl").asText()).isEqualTo(fileUrl);
        assertThat(publicSticker.path("sortNo").asInt()).isEqualTo(3);

        // 编辑名称、顺序，同时下架
        ApiResponse updated = put("/api/admin/stickers/SK-90", token,
                stickerBody("", "集成测试贴纸（改）", objectKey, 1, false));
        assertThat(updated.code()).isZero();
        assertThat(updated.data().path("name").asText()).isEqualTo("集成测试贴纸（改）");
        assertThat(updated.data().path("sortNo").asInt()).isEqualTo(1);
        assertThat(updated.data().path("status").asBoolean()).isFalse();
        assertThat(findById(get("/api/materials/manifest", null).data().path("stickers"), "SK-90")).isNull();

        // 单独上下架接口恢复上架
        ApiResponse on = put("/api/admin/stickers/SK-90/status", token,
                Map.of("status", 1, "reason", "集成测试上架"));
        assertThat(on.code()).isZero();
        assertThat(findById(get("/api/materials/manifest", null).data().path("stickers"), "SK-90")).isNotNull();

        // 删除后后台与公开目录均不可见
        ApiResponse deleted = delete("/api/admin/stickers/SK-90?reason=it-test", token);
        assertThat(deleted.code()).isZero();
        assertThat(findById(get("/api/admin/templates", token).data().path("stickerItems"), "SK-90")).isNull();

        Set<String> actions = operationActions(token);
        assertThat(actions).contains("STICKER_ITEM_CREATE", "STICKER_ITEM_UPDATE",
                "STICKER_ITEM_ON", "STICKER_ITEM_DELETE");
    }

    @Test
    void auditor_cannot_write_templates_or_stickers() {
        String superToken = superAdminToken();
        String auditorToken = createReadOnlyAuditor(superToken);
        String objectKey = "materials/templates/it-cover-auditor.jpg";
        insertOssTrace(objectKey, "https://oss.example.test/" + objectKey, "BACKGROUND");

        ApiResponse createTemplate = post("/api/admin/templates", auditorToken,
                templateBody("TPL-9002", "审计员模板", "实景影棚", objectKey, "自有设计", true, false, true));
        assertThat(createTemplate.code()).isEqualTo(20003);
        assertThat(createTemplate.message()).contains("权限");

        ApiResponse createSticker = post("/api/admin/stickers", auditorToken,
                stickerBody("SK-91", "审计员贴纸", objectKey, 1, true));
        assertThat(createSticker.code()).isEqualTo(20003);
        assertThat(createSticker.message()).contains("权限");
    }

    /* ---------------- 测试工具 ---------------- */

    private void insertOssTrace(String objectKey, String fileUrl, String category) {
        jdbc.update("INSERT INTO app_oss_object "
                        + "(bucket, object_key, file_url, original_name, content_type, file_size, file_hash, etag, "
                        + "category, biz_type, biz_id, visibility, uploader_type, uploader_id, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)",
                "photoshot-it", objectKey, fileUrl, "fixture.png", "image/png", 1024L, "", "", category,
                "", "", "PUBLIC", "ADMIN", 1L);
    }

    private Map<String, Object> templateBody(String code, String name, String category, String previewKey,
                                             String copyright, boolean blur, boolean stylize, boolean status) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("templateCode", code);
        body.put("templateName", name);
        body.put("category", category);
        body.put("sceneDesc", "集成测试场景");
        body.put("tags", List.of("测试", "影棚"));
        body.put("bundleVersion", "V1");
        body.put("bundleSizeMb", new BigDecimal("1.50"));
        body.put("previewKey", previewKey);
        body.put("copyrightSource", copyright);
        body.put("specText", "测试规格");
        body.put("assetDesc", "测试底图");
        body.put("supportBlur", blur);
        body.put("supportStylize", stylize);
        body.put("coverTone", 2);
        body.put("sortNo", 7);
        body.put("status", status);
        return body;
    }

    private Map<String, Object> stickerBody(String code, String name, String objectKey, int sortNo, boolean status) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("stickerCode", code);
        body.put("stickerName", name);
        body.put("objectKey", objectKey);
        body.put("sortNo", sortNo);
        body.put("status", status);
        return body;
    }

    private JsonNode findById(JsonNode list, String id) {
        if (list == null || !list.isArray()) {
            return null;
        }
        for (JsonNode item : list) {
            if (id.equals(item.path("id").asText())) {
                return item;
            }
        }
        return null;
    }

    private Set<String> operationActions(String adminToken) {
        Set<String> actions = new LinkedHashSet<>();
        for (JsonNode log : get("/api/admin/audit/operation-logs", adminToken).data()) {
            actions.add(log.path("action").asText());
        }
        return actions;
    }

    private String createReadOnlyAuditor(String superToken) {
        String username = uniqueUsername("itmat");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("password", "itpass1234");
        body.put("realName", "素材集成测试审计员");
        body.put("phoneMasked", "138****0098");
        body.put("emailMasked", "it***@photoshot.com");
        body.put("roleCode", "AUDITOR");
        assertThat(post("/api/admin/admins", superToken, body).code()).isZero();

        ApiResponse first = adminLogin(username, "itpass1234");
        assertThat(first.code()).isZero();
        String firstToken = first.data().path("token").asText();
        assertThat(post("/api/admin/auth/change-password", firstToken,
                Map.of("oldPassword", "itpass1234", "newPassword", "newpass1234")).code()).isZero();
        ApiResponse relogin = adminLogin(username, "newpass1234");
        assertThat(relogin.code()).isZero();
        return relogin.data().path("token").asText();
    }
}

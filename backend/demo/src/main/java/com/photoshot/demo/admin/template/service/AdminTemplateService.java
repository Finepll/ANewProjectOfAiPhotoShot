package com.photoshot.demo.admin.template.service;

import com.photoshot.demo.admin.service.AdminAuthService;
import com.photoshot.demo.admin.template.dao.AdminTemplateDao;
import com.photoshot.demo.admin.template.dao.AdminTemplateDao.TemplateRecord;
import com.photoshot.demo.admin.template.dto.TemplateUpsertRequest;
import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.oss.OssObjectDao;
import com.photoshot.demo.oss.OssObjectDao.OssObjectRow;
import com.photoshot.demo.security.LoginUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 背景模板管理（F-ADM-01）。
 *
 * <p>模板封面只保存 objectKey；保存时强制校验该对象已经在 app_oss_object 留痕，
 * 并把对象关联到 STUDIO_TEMPLATE，展示 URL 始终由留痕记录解析，避免手填外链。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminTemplateService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^TPL-(\\d+)$");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String BIZ_TYPE = "STUDIO_TEMPLATE";

    private final AdminTemplateDao templateDao;
    private final OssObjectDao ossObjectDao;
    private final AdminAuthService adminAuthService;
    private final ObjectMapper objectMapper;

    @Transactional
    public Map<String, Object> create(TemplateUpsertRequest request, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        String code = normalizeRequestedCode(request.templateCode());
        if (code.isEmpty()) {
            code = nextCode();
        } else if (templateDao.codeExists(code)) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "模板编号已存在，请更换编号");
        }

        TemplateRecord row = build(code, request);
        requirePreviewTrace(row.previewKey());
        templateDao.insert(row, operator.name(), LocalDateTime.now());
        ossObjectDao.linkBusiness(row.previewKey(), BIZ_TYPE, code);
        TemplateRecord saved = requireTemplate(code);
        adminAuthService.audit("TEMPLATE", "TEMPLATE_CREATE", code,
                null, toJson(snapshot(saved)), clientIp);
        log.info("模板创建 code={} operator={} previewKey={}", code, operator.name(), saved.previewKey());
        return view(saved);
    }

    @Transactional
    public Map<String, Object> update(String code, TemplateUpsertRequest request, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        TemplateRecord before = requireTemplate(code);
        String requestedCode = normalizeRequestedCode(request.templateCode());
        if (!requestedCode.isEmpty() && !before.code().equalsIgnoreCase(requestedCode)) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "模板编号创建后不可修改");
        }

        TemplateRecord row = build(before.code(), request);
        requirePreviewTrace(row.previewKey());
        int updated = templateDao.update(row, operator.name(), LocalDateTime.now());
        if (updated == 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "模板不存在或已被删除");
        }
        ossObjectDao.linkBusiness(row.previewKey(), BIZ_TYPE, before.code());
        TemplateRecord after = requireTemplate(before.code());
        adminAuthService.audit("TEMPLATE", "TEMPLATE_UPDATE", before.code(),
                toJson(snapshot(before)), toJson(snapshot(after)), clientIp);
        log.info("模板更新 code={} operator={} previewKey={}", before.code(), operator.name(),
                after.previewKey());
        return view(after);
    }

    @Transactional
    public Map<String, Object> updateStatus(String code, int status, String reason, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        TemplateRecord before = requireTemplate(code);
        int normalized = status == 1 ? 1 : 0;
        if (normalized == 1 && before.copyrightSource().contains("待补充")) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "版权来源未登记，不允许上架");
        }
        int updated = templateDao.updateStatus(before.code(), normalized, operator.name(), LocalDateTime.now());
        if (updated == 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "模板不存在或已被删除");
        }
        TemplateRecord after = requireTemplate(before.code());
        Map<String, Object> beforeJson = snapshot(before);
        beforeJson.put("reason", reason == null ? "" : reason.trim());
        adminAuthService.audit("TEMPLATE", normalized == 1 ? "TEMPLATE_ON" : "TEMPLATE_OFF",
                before.code(), toJson(beforeJson), toJson(snapshot(after)), clientIp);
        log.info("模板上下架 code={} status={} operator={}", before.code(), normalized, operator.name());
        return view(after);
    }

    @Transactional
    public void delete(String code, String reason, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        TemplateRecord before = requireTemplate(code);
        if (before.referencedCount() > 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID,
                    "该模板已被 " + before.referencedCount() + " 个历史工程引用，只能下架不能删除");
        }
        templateDao.deleteByCode(before.code());
        Map<String, Object> beforeJson = snapshot(before);
        beforeJson.put("reason", reason == null ? "" : reason.trim());
        adminAuthService.audit("TEMPLATE", "TEMPLATE_DELETE", before.code(),
                toJson(beforeJson), null, clientIp);
        log.info("模板删除 code={} operator={}", before.code(), operator.name());
    }

    /* ---------------- 内部 ---------------- */

    private TemplateRecord requireTemplate(String code) {
        return templateDao.findByCode(code)
                .orElseThrow(() -> BizException.of(ErrorCodes.PARAM_INVALID, "模板不存在或已被删除"));
    }

    private OssObjectRow requirePreviewTrace(String previewKey) {
        return ossObjectDao.findByObjectKey(previewKey)
                .orElseThrow(() -> BizException.of(ErrorCodes.PARAM_INVALID,
                        "封面图片未在 OSS 留痕，请重新上传封面后再保存"));
    }

    private TemplateRecord build(String code, TemplateUpsertRequest request) {
        String name = trim(request.templateName());
        if (name.isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "请填写模板名称");
        }
        String category = trim(request.category());
        if (category.isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "请选择模板分类");
        }
        String copyright = trim(request.copyrightSource());
        if (copyright.isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "请登记版权来源");
        }
        boolean status = request.status();
        if (status && copyright.contains("待补充")) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "版权来源未登记，不允许上架");
        }

        boolean idPhoto = "证件照".equals(category);
        boolean supportBlur = !idPhoto && request.supportBlur();
        boolean supportStylize = !idPhoto && request.supportStylize();
        BigDecimal size = request.bundleSizeMb() == null ? BigDecimal.ZERO : request.bundleSizeMb();
        if (size.compareTo(BigDecimal.ZERO) < 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "素材体积不能为负数");
        }

        String previewKey = trim(request.previewKey());
        if (previewKey.isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "请先上传并选择封面图片");
        }
        return new TemplateRecord(
                code,
                name,
                category,
                trim(request.sceneDesc()),
                String.join(",", normalizeTags(request.tags())),
                StringUtils.hasText(request.bundleVersion()) ? request.bundleVersion().trim() : "V1",
                size,
                previewKey,
                copyright,
                trim(request.specText()),
                trim(request.assetDesc()),
                supportBlur ? 1 : 0,
                supportStylize ? 1 : 0,
                request.coverTone() == null ? 0 : request.coverTone(),
                0,
                request.sortNo() == null ? 0 : request.sortNo(),
                status ? 1 : 0,
                "system",
                null
        );
    }

    private String normalizeRequestedCode(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private String nextCode() {
        int max = 6000;
        for (String code : templateDao.listCodes()) {
            Matcher matcher = CODE_PATTERN.matcher(code == null ? "" : code.toUpperCase(Locale.ROOT));
            if (matcher.matches()) {
                max = Math.max(max, Integer.parseInt(matcher.group(1)));
            }
        }
        return "TPL-" + (max + 1);
    }

    private List<String> normalizeTags(List<String> tags) {
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        if (tags != null) {
            for (String tag : tags) {
                String value = trim(tag);
                if (!value.isEmpty()) {
                    normalized.add(value);
                }
            }
        }
        return new ArrayList<>(normalized);
    }

    private Map<String, Object> view(TemplateRecord row) {
        String previewUrl = ossObjectDao.findByObjectKey(row.previewKey())
                .map(OssObjectRow::fileUrl)
                .orElse("");
        List<String> tagList = splitTags(row.tags());
        return map(
                "id", row.code(),
                "templateCode", row.code(),
                "name", row.name(),
                "templateName", row.name(),
                "category", row.category(),
                "sceneDesc", row.sceneDesc(),
                "theme", row.sceneDesc(),
                "tags", tagList,
                "bundleVersion", row.bundleVersion(),
                "bundleSizeMb", row.bundleSizeMb(),
                "size", row.bundleSizeMb(),
                "previewKey", row.previewKey(),
                "previewUrl", previewUrl,
                "coverUrl", previewUrl,
                "copyrightSource", row.copyrightSource(),
                "copyright", row.copyrightSource(),
                "specText", row.specText(),
                "spec", row.specText(),
                "assetDesc", row.assetDesc(),
                "assets", row.assetDesc(),
                "supportBlur", row.supportBlur() == 1,
                "blur", row.supportBlur() == 1,
                "supportStylize", row.supportStylize() == 1,
                "stylize", row.supportStylize() == 1,
                "coverTone", row.coverTone(),
                "cover", row.coverTone(),
                "sortNo", row.sortNo(),
                "sort", row.sortNo(),
                "referencedCount", row.referencedCount(),
                "referenced", row.referencedCount(),
                "status", row.status() == 1,
                "updatedBy", row.updatedBy(),
                "updatedAt", row.updatedAt() == null ? null : TIME_FORMAT.format(row.updatedAt())
        );
    }

    private Map<String, Object> snapshot(TemplateRecord row) {
        return map(
                "templateCode", row.code(),
                "templateName", row.name(),
                "category", row.category(),
                "sceneDesc", row.sceneDesc(),
                "tags", splitTags(row.tags()),
                "bundleVersion", row.bundleVersion(),
                "bundleSizeMb", row.bundleSizeMb(),
                "previewKey", row.previewKey(),
                "copyrightSource", row.copyrightSource(),
                "specText", row.specText(),
                "assetDesc", row.assetDesc(),
                "supportBlur", row.supportBlur(),
                "supportStylize", row.supportStylize(),
                "coverTone", row.coverTone(),
                "sortNo", row.sortNo(),
                "status", row.status(),
                "referencedCount", row.referencedCount()
        );
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("JSON 序列化失败", exception);
        }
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

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return map;
    }
}

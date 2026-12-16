package com.photoshot.demo.admin.sticker.service;

import com.photoshot.demo.admin.service.AdminAuthService;
import com.photoshot.demo.admin.sticker.dao.AdminStickerDao;
import com.photoshot.demo.admin.sticker.dao.AdminStickerDao.StickerRecord;
import com.photoshot.demo.admin.sticker.dto.StickerUpsertRequest;
import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.oss.OssObjectDao;
import com.photoshot.demo.oss.OssObjectDao.OssObjectRow;
import com.photoshot.demo.security.LoginUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 单张图像贴纸管理（F-ADM-01）。
 *
 * <p>image_url 不接受前端手填，统一由 object_key 在 app_oss_object 的留痕记录解析并写入。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminStickerService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^SK-(\\d+)$");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String BIZ_TYPE = "STICKER_ITEM";

    private final AdminStickerDao stickerDao;
    private final OssObjectDao ossObjectDao;
    private final AdminAuthService adminAuthService;
    private final ObjectMapper objectMapper;

    @Transactional
    public Map<String, Object> create(StickerUpsertRequest request, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        String code = normalizeCode(request.stickerCode());
        if (code.isEmpty()) {
            code = nextCode();
        } else if (stickerDao.codeExists(code)) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "贴纸编号已存在，请更换编号");
        }

        StickerRecord row = build(code, request);
        stickerDao.insert(row, operator.name(), LocalDateTime.now());
        ossObjectDao.linkBusiness(row.objectKey(), BIZ_TYPE, code);
        StickerRecord saved = requireSticker(code);
        adminAuthService.audit("STICKER", "STICKER_ITEM_CREATE", code,
                null, toJson(snapshot(saved)), clientIp);
        log.info("贴纸创建 code={} operator={} objectKey={}", code, operator.name(), saved.objectKey());
        return view(saved);
    }

    @Transactional
    public Map<String, Object> update(String code, StickerUpsertRequest request, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        StickerRecord before = requireSticker(code);
        String requestedCode = normalizeCode(request.stickerCode());
        if (!requestedCode.isEmpty() && !before.code().equalsIgnoreCase(requestedCode)) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "贴纸编号创建后不可修改");
        }

        StickerRecord row = build(before.code(), request);
        int updated = stickerDao.update(row, operator.name(), LocalDateTime.now());
        if (updated == 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "贴纸不存在或已被删除");
        }
        ossObjectDao.linkBusiness(row.objectKey(), BIZ_TYPE, before.code());
        StickerRecord after = requireSticker(before.code());
        adminAuthService.audit("STICKER", "STICKER_ITEM_UPDATE", before.code(),
                toJson(snapshot(before)), toJson(snapshot(after)), clientIp);
        log.info("贴纸更新 code={} operator={} objectKey={}", before.code(), operator.name(),
                after.objectKey());
        return view(after);
    }

    @Transactional
    public Map<String, Object> updateStatus(String code, int status, String reason, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        StickerRecord before = requireSticker(code);
        int normalized = status == 1 ? 1 : 0;
        int updated = stickerDao.updateStatus(before.code(), normalized, operator.name(), LocalDateTime.now());
        if (updated == 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "贴纸不存在或已被删除");
        }
        StickerRecord after = requireSticker(before.code());
        Map<String, Object> beforeJson = snapshot(before);
        beforeJson.put("reason", reason == null ? "" : reason.trim());
        adminAuthService.audit("STICKER", normalized == 1 ? "STICKER_ITEM_ON" : "STICKER_ITEM_OFF",
                before.code(), toJson(beforeJson), toJson(snapshot(after)), clientIp);
        log.info("贴纸上下架 code={} status={} operator={}", before.code(), normalized, operator.name());
        return view(after);
    }

    @Transactional
    public void delete(String code, String reason, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        StickerRecord before = requireSticker(code);
        stickerDao.deleteByCode(before.code());
        Map<String, Object> beforeJson = snapshot(before);
        beforeJson.put("reason", reason == null ? "" : reason.trim());
        adminAuthService.audit("STICKER", "STICKER_ITEM_DELETE", before.code(),
                toJson(beforeJson), null, clientIp);
        log.info("贴纸删除 code={} operator={}", before.code(), operator.name());
    }

    /* ---------------- 内部 ---------------- */

    private StickerRecord requireSticker(String code) {
        return stickerDao.findByCode(code)
                .orElseThrow(() -> BizException.of(ErrorCodes.PARAM_INVALID, "贴纸不存在或已被删除"));
    }

    private StickerRecord build(String code, StickerUpsertRequest request) {
        String name = trim(request.stickerName());
        if (name.isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "请填写贴纸名称");
        }
        String objectKey = trim(request.objectKey());
        if (objectKey.isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "请先上传并选择贴纸图片");
        }
        OssObjectRow trace = ossObjectDao.findByObjectKey(objectKey)
                .orElseThrow(() -> BizException.of(ErrorCodes.PARAM_INVALID,
                        "贴纸图片未在 OSS 留痕，请重新上传后再保存"));
        return new StickerRecord(
                code,
                name,
                objectKey,
                trace.fileUrl(),
                request.sortNo() == null ? 0 : request.sortNo(),
                request.status() ? 1 : 0,
                "system",
                null
        );
    }

    private String normalizeCode(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private String nextCode() {
        int max = -1;
        for (String code : stickerDao.listCodes()) {
            Matcher matcher = CODE_PATTERN.matcher(code == null ? "" : code.toUpperCase(Locale.ROOT));
            if (matcher.matches()) {
                max = Math.max(max, Integer.parseInt(matcher.group(1)));
            }
        }
        int next = max + 1;
        return next < 10 ? String.format(Locale.ROOT, "SK-%02d", next) : "SK-" + next;
    }

    private Map<String, Object> view(StickerRecord row) {
        String imageUrl = ossObjectDao.findByObjectKey(row.objectKey())
                .map(OssObjectRow::fileUrl)
                .orElse(row.imageUrl());
        return map(
                "id", row.code(),
                "stickerCode", row.code(),
                "name", row.name(),
                "stickerName", row.name(),
                "objectKey", row.objectKey(),
                "imageUrl", imageUrl,
                "url", imageUrl,
                "sortNo", row.sortNo(),
                "sort", row.sortNo(),
                "status", row.status() == 1,
                "updatedBy", row.updatedBy(),
                "updatedAt", row.updatedAt() == null ? null : TIME_FORMAT.format(row.updatedAt())
        );
    }

    private Map<String, Object> snapshot(StickerRecord row) {
        return map(
                "stickerCode", row.code(),
                "stickerName", row.name(),
                "objectKey", row.objectKey(),
                "imageUrl", row.imageUrl(),
                "sortNo", row.sortNo(),
                "status", row.status()
        );
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("JSON 序列化失败", exception);
        }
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

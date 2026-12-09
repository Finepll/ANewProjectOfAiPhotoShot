package com.photoshot.demo.oss;

import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.PutObjectResult;
import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.config.AppProperties;
import com.photoshot.demo.security.LoginUser;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.UUID;

/**
 * OSS 图片上传与数据库留痕。
 *
 * 顺序固定为：校验图片 -> 上传 OSS -> 写 app_oss_object。
 * 如果数据库写入失败，则删除刚上传的 OSS 对象，避免出现“OSS 有图、库里查不到 URL”的孤儿文件。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OssStorageService {

    private static final DateTimeFormatter DATE_PREFIX = DateTimeFormatter.BASIC_ISO_DATE;
    private static final int MAX_ORIGINAL_NAME_LENGTH = 255;

    private final AppProperties properties;
    private final OssObjectDao objectDao;

    private volatile OSS client;

    @PostConstruct
    public void initialize() {
        AppProperties.Oss oss = properties.getOss();
        if (!oss.isEnabled() || !configured(oss)) {
            log.warn("OSS 未配置或未启用，管理端上传接口将返回配置错误");
            return;
        }
        client = new OSSClientBuilder().build(oss.getEndpoint(), oss.getAccessKeyId(), oss.getAccessKeySecret());
        log.info("OSS 已启用：bucket={}, endpoint={}", oss.getBucket(), oss.getEndpoint());
    }

    @PreDestroy
    public void shutdown() {
        if (client != null) {
            client.shutdown();
        }
    }

    public OssUploadResult upload(MultipartFile file, String categoryValue, String bizType, String bizId,
                                  LoginUser uploader) {
        AppProperties.Oss oss = properties.getOss();
        requireConfigured(oss);
        validateFile(file, oss);

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException exception) {
            throw BizException.of(ErrorCodes.FILE_INVALID, "图片读取失败，请重新选择");
        }

        ImageType imageType = detectImageType(bytes);
        if (imageType == null) {
            throw BizException.of(ErrorCodes.FILE_INVALID, "仅支持 JPG、PNG、WebP 图片");
        }

        OssCategory category = OssCategory.parse(categoryValue);
        String originalName = safeOriginalName(file.getOriginalFilename());
        String objectKey = buildObjectKey(category, originalName, imageType.extension());
        String fileUrl = buildFileUrl(oss, objectKey);
        String fileHash = sha256(bytes);
        String etag = "";

        try {
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentLength(bytes.length);
            metadata.setContentType(imageType.contentType());
            metadata.setCacheControl("public,max-age=31536000,immutable");
            PutObjectResult result = client.putObject(oss.getBucket(), objectKey, new ByteArrayInputStream(bytes),
                    metadata);
            etag = normalizeEtag(result.getETag());
        } catch (OSSException | ClientException exception) {
            log.error("OSS 上传失败：bucket={}, objectKey={}, reason={}", oss.getBucket(), objectKey,
                    exception.getMessage());
            throw BizException.of(ErrorCodes.OSS_UPLOAD_FAILED, "图片上传失败，请稍后重试");
        }

        long id;
        try {
            id = objectDao.insert(
                    oss.getBucket(),
                    objectKey,
                    fileUrl,
                    originalName,
                    imageType.contentType(),
                    bytes.length,
                    fileHash,
                    etag,
                    category.name(),
                    truncate(bizType, 32),
                    truncate(bizId, 64),
                    "PUBLIC",
                    uploader == null ? "SYSTEM" : uploader.type(),
                    uploader == null ? 0 : uploader.id()
            );
        } catch (RuntimeException databaseException) {
            rollbackObject(oss.getBucket(), objectKey);
            log.error("OSS 已上传但数据库留痕失败，已回滚对象：bucket={}, objectKey={}, reason={}",
                    oss.getBucket(), objectKey, databaseException.getMessage());
            throw BizException.of(ErrorCodes.OSS_UPLOAD_FAILED, "图片留痕失败，已撤销上传，请重试");
        }

        return new OssUploadResult(id, oss.getBucket(), objectKey, fileUrl, imageType.contentType(), bytes.length,
                etag, category.name(), LocalDateTime.now());
    }

    public java.util.List<OssObjectDao.OssObjectRow> list(String categoryValue, int limit) {
        String category = null;
        if (StringUtils.hasText(categoryValue)) {
            category = OssCategory.parse(categoryValue).name();
        }
        return objectDao.list(category, limit);
    }

    private void requireConfigured(AppProperties.Oss oss) {
        if (!oss.isEnabled()) {
            throw BizException.of(ErrorCodes.OSS_NOT_CONFIGURED, "OSS 未启用，请先配置服务端凭证");
        }
        if (!configured(oss)) {
            throw BizException.of(ErrorCodes.OSS_NOT_CONFIGURED,
                    "OSS 未配置，请设置 OSS_ACCESS_KEY_ID 与 OSS_ACCESS_KEY_SECRET");
        }
    }

    private boolean configured(AppProperties.Oss oss) {
        return StringUtils.hasText(oss.getEndpoint())
                && StringUtils.hasText(oss.getAccessKeyId())
                && StringUtils.hasText(oss.getAccessKeySecret())
                && StringUtils.hasText(oss.getBucket());
    }

    private void validateFile(MultipartFile file, AppProperties.Oss oss) {
        if (file == null || file.isEmpty()) {
            throw BizException.of(ErrorCodes.FILE_INVALID, "请选择要上传的图片");
        }
        if (file.getSize() > oss.getMaxFileBytes()) {
            throw BizException.of(ErrorCodes.FILE_INVALID, "图片不能超过 10MB");
        }
    }

    private String buildObjectKey(OssCategory category, String originalName, String extension) {
        String stem = originalName.replaceFirst("\\.[^.]+$", "")
                .replaceAll("[^A-Za-z0-9_-]", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-|-$", "");
        if (!StringUtils.hasText(stem)) {
            stem = "image";
        }
        if (stem.length() > 48) {
            stem = stem.substring(0, 48);
        }
        String uuid = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return category.prefix() + "/" + LocalDate.now().format(DATE_PREFIX) + "/" + uuid + "-" + stem + "."
                + extension;
    }

    private String buildFileUrl(AppProperties.Oss oss, String objectKey) {
        String baseUrl = oss.getPublicBaseUrl();
        if (!StringUtils.hasText(baseUrl)) {
            baseUrl = "https://" + oss.getBucket() + "." + endpointHost(oss.getEndpoint());
        }
        return baseUrl.replaceAll("/+$", "") + "/" + objectKey;
    }

    private String endpointHost(String endpoint) {
        return endpoint.replaceFirst("^https?://", "").replaceAll("/+$", "");
    }

    private String safeOriginalName(String originalName) {
        if (!StringUtils.hasText(originalName)) {
            return "image";
        }
        String normalized = originalName.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        if (lastSlash >= 0) {
            normalized = normalized.substring(lastSlash + 1);
        }
        return truncate(normalized.trim(), MAX_ORIGINAL_NAME_LENGTH);
    }

    private String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("JVM 不支持 SHA-256", exception);
        }
    }

    private String normalizeEtag(String etag) {
        if (etag == null) {
            return "";
        }
        return etag.replace("\"", "");
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }

    private void rollbackObject(String bucket, String objectKey) {
        try {
            client.deleteObject(bucket, objectKey);
        } catch (RuntimeException rollbackException) {
            log.error("回滚 OSS 对象失败：bucket={}, objectKey={}, reason={}", bucket, objectKey,
                    rollbackException.getMessage());
        }
    }

    private ImageType detectImageType(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return new ImageType("image/jpeg", "jpg");
        }
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A) {
            return new ImageType("image/png", "png");
        }
        if (bytes.length >= 12
                && new String(bytes, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")
                && new String(bytes, 8, 4, StandardCharsets.US_ASCII).equals("WEBP")) {
            return new ImageType("image/webp", "webp");
        }
        return null;
    }

    private record ImageType(String contentType, String extension) {
    }
}

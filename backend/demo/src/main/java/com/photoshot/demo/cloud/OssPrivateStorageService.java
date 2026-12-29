package com.photoshot.demo.cloud;

import com.aliyun.oss.ClientException;
import com.aliyun.oss.HttpMethod;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.GeneratePresignedUrlRequest;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.PutObjectResult;
import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.config.AppProperties;
import com.photoshot.demo.oss.OssObjectDao;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.HexFormat;

/**
 * 私有 OSS 存储：原图与生成结果。对象私有，只能通过短期签名 URL 访问。
 * 每次上传仍写入 app_oss_object 留痕（visibility=PRIVATE，file_url 为不含签名的规范地址）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OssPrivateStorageService implements PrivateObjectStorage {

    private static final DateTimeFormatter DATE_PREFIX = DateTimeFormatter.BASIC_ISO_DATE;

    private final AppProperties properties;
    private final OssObjectDao objectDao;

    private volatile OSS client;

    @PostConstruct
    public void initialize() {
        if (!resolvedConfigured()) {
            log.warn("私有 OSS 未配置或未启用，云端生成接口将返回配置错误");
            return;
        }
        client = new OSSClientBuilder().build(resolvedEndpoint(), resolvedAccessKeyId(), resolvedSecret());
        log.info("私有 OSS 已启用：bucket={}, endpoint={}", bucket(), resolvedEndpoint());
    }

    @PreDestroy
    public void shutdown() {
        if (client != null) {
            client.shutdown();
        }
    }

    @Override
    public boolean configured() {
        return properties.getCloud().isEnabled() && resolvedConfigured() && client != null;
    }

    @Override
    public String bucket() {
        return properties.getCloud().getPrivateBucket();
    }

    @Override
    public StoredObject putInput(String taskNo, byte[] bytes, String contentType, String extension, long userId) {
        String key = buildKey(properties.getCloud().getInputPrefix(), taskNo, extension);
        return put(key, bytes, contentType, "CLOUD_INPUT", taskNo, userId);
    }

    @Override
    public StoredObject putResult(String taskNo, byte[] bytes, String contentType, String extension, long userId) {
        String key = buildKey(properties.getCloud().getResultPrefix(), taskNo, extension);
        return put(key, bytes, contentType, "CLOUD_RESULT", taskNo, userId);
    }

    private StoredObject put(String key, byte[] bytes, String contentType, String bizType, String taskNo,
                             long userId) {
        if (!configured()) {
            throw BizException.of(ErrorCodes.CLOUD_NOT_CONFIGURED, "云端生成存储未配置，请检查私有 OSS 凭证");
        }
        String bucket = bucket();
        String hash = sha256(bytes);
        String canonicalUrl = canonicalUrl(bucket, key);
        String etag = "";
        String etagRaw = "";
        try {
            ObjectMetadata metadata = new ObjectMetadata();
            metadata.setContentLength(bytes.length);
            metadata.setContentType(contentType);
            metadata.setCacheControl("private,no-store");
            PutObjectResult result = client.putObject(bucket, key, new ByteArrayInputStream(bytes), metadata);
            etagRaw = result.getETag() == null ? "" : result.getETag();
            etag = etagRaw.replace("\"", "");
        } catch (OSSException | ClientException exception) {
            log.error("私有 OSS 上传失败：bucket={}, objectKey={}, reason={}", bucket, key, exception.getMessage());
            throw BizException.of(ErrorCodes.OSS_UPLOAD_FAILED, "云端存储上传失败，请稍后重试");
        }

        String originalName = taskNo + (bizType.equals("CLOUD_INPUT") ? "-input" : "-result")
                + extensionForName(key);
        try {
            objectDao.insert(bucket, key, canonicalUrl, originalName, contentType, bytes.length, hash, etag,
                    "OTHER", bizType, taskNo, "PRIVATE", "USER", userId);
        } catch (RuntimeException databaseException) {
            rollbackQuietly(key);
            log.error("私有 OSS 已上传但留痕失败，已回滚对象：bucket={}, objectKey={}, reason={}",
                    bucket, key, databaseException.getMessage());
            throw BizException.of(ErrorCodes.OSS_UPLOAD_FAILED, "云端存储留痕失败，已撤销上传，请重试");
        }
        return new StoredObject(bucket, key, canonicalUrl, contentType, bytes.length, hash, etag);
    }

    @Override
    public void delete(String objectKey) {
        if (!StringUtils.hasText(objectKey)) {
            return;
        }
        if (!configured()) {
            throw BizException.of(ErrorCodes.CLOUD_NOT_CONFIGURED, "云端生成存储未配置");
        }
        try {
            client.deleteObject(bucket(), objectKey);
        } catch (OSSException | ClientException exception) {
            log.error("私有 OSS 删除失败：bucket={}, objectKey={}, reason={}", bucket(), objectKey,
                    exception.getMessage());
            throw BizException.of(ErrorCodes.CLOUD_GENERATION_FAILED, "云端存储删除失败");
        }
    }

    @Override
    public byte[] getObject(String objectKey) {
        if (!configured()) {
            throw BizException.of(ErrorCodes.CLOUD_NOT_CONFIGURED, "云端生成存储未配置");
        }
        try (InputStream input = client.getObject(bucket(), objectKey).getObjectContent()) {
            return input.readAllBytes();
        } catch (OSSException exception) {
            log.error("私有 OSS 读取失败：bucket={}, objectKey={}, code={}, reason={}",
                    bucket(), objectKey, exception.getErrorCode(), exception.getMessage());
            if ("NoSuchKey".equals(exception.getErrorCode())) {
                throw BizException.of(ErrorCodes.CLOUD_TASK_STATE_INVALID, "结果已过期或已被清理");
            }
            throw BizException.of(ErrorCodes.CLOUD_GENERATION_FAILED, "读取云端结果失败，请稍后重试");
        } catch (ClientException | IOException exception) {
            log.error("私有 OSS 读取异常：bucket={}, objectKey={}, reason={}",
                    bucket(), objectKey, exception.getMessage());
            throw BizException.of(ErrorCodes.CLOUD_GENERATION_FAILED, "读取云端结果失败，请稍后重试");
        }
    }

    @Override
    public String signedGetUrl(String objectKey, int expireSeconds) {
        if (!configured()) {
            throw BizException.of(ErrorCodes.CLOUD_NOT_CONFIGURED, "云端生成存储未配置");
        }
        int ttl = Math.max(60, Math.min(expireSeconds, 7 * 24 * 3600));
        Date expiration = Date.from(Instant.now().plusSeconds(ttl));
        GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(bucket(), objectKey, HttpMethod.GET);
        request.setExpiration(expiration);
        try {
            URL url = client.generatePresignedUrl(request);
            return url.toString();
        } catch (OSSException | ClientException exception) {
            log.error("私有 OSS 签名失败：bucket={}, objectKey={}", bucket(), objectKey);
            throw BizException.of(ErrorCodes.CLOUD_GENERATION_FAILED, "生成查看地址失败，请稍后重试");
        }
    }

    private String buildKey(String prefix, String taskNo, String extension) {
        String base = StringUtils.hasText(prefix) ? prefix.replaceAll("/+$", "") : "cloud";
        String safeTaskNo = taskNo.replaceAll("[^A-Za-z0-9_-]", "-");
        return base + "/" + LocalDate.now().format(DATE_PREFIX) + "/" + safeTaskNo + "." + extension;
    }

    private String canonicalUrl(String bucket, String key) {
        return "https://" + bucket + "." + endpointHost(resolvedEndpoint()) + "/" + key;
    }

    private String endpointHost(String endpoint) {
        return endpoint.replaceFirst("^https?://", "").replaceAll("/+$", "");
    }

    private String extensionForName(String key) {
        int dot = key.lastIndexOf('.');
        return dot < 0 ? "" : key.substring(dot);
    }

    private void rollbackQuietly(String key) {
        try {
            client.deleteObject(bucket(), key);
        } catch (RuntimeException exception) {
            log.error("回滚私有 OSS 对象失败：bucket={}, objectKey={}", bucket(), key);
        }
    }

    private boolean resolvedConfigured() {
        AppProperties.Cloud cloud = properties.getCloud();
        return StringUtils.hasText(resolvedEndpoint())
                && StringUtils.hasText(resolvedAccessKeyId())
                && StringUtils.hasText(resolvedSecret())
                && StringUtils.hasText(cloud.getPrivateBucket());
    }

    private String resolvedEndpoint() {
        AppProperties.Cloud cloud = properties.getCloud();
        return StringUtils.hasText(cloud.getEndpoint()) ? cloud.getEndpoint() : properties.getOss().getEndpoint();
    }

    private String resolvedAccessKeyId() {
        AppProperties.Cloud cloud = properties.getCloud();
        return StringUtils.hasText(cloud.getAccessKeyId())
                ? cloud.getAccessKeyId() : properties.getOss().getAccessKeyId();
    }

    private String resolvedSecret() {
        AppProperties.Cloud cloud = properties.getCloud();
        return StringUtils.hasText(cloud.getAccessKeySecret())
                ? cloud.getAccessKeySecret() : properties.getOss().getAccessKeySecret();
    }

    private String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("JVM 不支持 SHA-256", exception);
        }
    }
}

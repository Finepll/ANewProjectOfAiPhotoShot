package com.photoshot.demo.matte;

import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.config.AppProperties;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;

/**
 * 将照片转发给电脑本机的 matting-service，不写数据库、不写 OSS。
 *
 * 隐私边界：图片只在 Spring Boot 内存与本地 Python 服务内存中处理，
 * 抠图结果以 Base64 返回，质检结果只返回数值结论，二者都不打印图片内容。
 */
@Slf4j
@Service
public class MatteService {

    private static final Set<String> QUALITY_SHARPNESS = Set.of("clear", "slightly_blurry", "blurry");
    private static final Set<String> QUALITY_EXPOSURE = Set.of("normal", "dark", "bright");
    private static final Set<String> QUALITY_POSES = Set.of("frontal", "tilted", "turned", "unknown");
    private static final Set<String> QUALITY_ISSUES = Set.of(
            "NO_FACE", "MULTI_FACE", "NOT_FRONTAL", "TOO_DARK", "TOO_BRIGHT",
            "SLIGHTLY_BLURRY", "BLURRY");
    private static final long QUALITY_MAX_RESPONSE_BYTES = 256L * 1024;

    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final Semaphore permits;

    public MatteService(AppProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        AppProperties.Matting config = properties.getMatting();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeout(config.getConnectTimeoutMs())))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        this.permits = new Semaphore(Math.max(1, config.getMaxConcurrent()), true);
    }

    @PreDestroy
    public void close() {
        httpClient.close();
    }

    public MatteResult matte(MultipartFile file) {
        AppProperties.Matting config = properties.getMatting();
        ValidatedImage input = readAndValidate(file, config, LocalOperation.MATTE.emptySubject());
        ServiceReply reply = sendLocal(LocalOperation.MATTE, input, config);
        if (reply.statusCode() != 200) {
            log.warn("本机抠图服务返回异常状态: status={}", reply.statusCode());
            throw BizException.of(ErrorCodes.MATTE_FAILED, "抠图服务未能处理这张照片");
        }
        String contentType = reply.contentType();
        if (!contentType.toLowerCase(Locale.ROOT).startsWith("image/png")) {
            log.warn("本机抠图服务返回了非 PNG 结果: contentType={}", contentType);
            throw BizException.of(ErrorCodes.MATTE_FAILED, "抠图结果格式异常");
        }
        Dimensions dimensions = parsePng(reply.body());
        String engine = StringUtils.hasText(reply.mattingEngine())
                ? reply.mattingEngine()
                : config.getEngine();
        return new MatteResult(
                Base64.getEncoder().encodeToString(reply.body()),
                "image/png",
                engine,
                dimensions.width(),
                dimensions.height(),
                reply.body().length
        );
    }

    public PhotoQualityResult quality(MultipartFile file) {
        AppProperties.Matting config = properties.getMatting();
        ValidatedImage input = readAndValidate(file, config, LocalOperation.QUALITY.emptySubject());
        ServiceReply reply = sendLocal(LocalOperation.QUALITY, input, config);
        if (reply.statusCode() != 200) {
            log.warn("本机质检服务返回异常状态: status={}", reply.statusCode());
            throw BizException.of(ErrorCodes.QUALITY_FAILED, "质检服务未能处理这张照片");
        }
        if (!reply.contentType().toLowerCase(Locale.ROOT).startsWith("application/json")) {
            log.warn("本机质检服务返回了非 JSON 结果: contentType={}", reply.contentType());
            throw BizException.of(ErrorCodes.QUALITY_FAILED, "质检结果格式异常");
        }
        PhotoQualityResult result = parseQuality(reply.body());
        validateQuality(result);
        return result;
    }

    public MatteHealth health() {
        AppProperties.Matting config = properties.getMatting();
        try {
            HttpRequest request = HttpRequest.newBuilder(serviceUri("/health", config, LocalOperation.MATTE))
                    .timeout(Duration.ofMillis(timeout(config.getHealthTimeoutMs())))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200 || !StringUtils.hasText(response.body())) {
                return downHealth(config);
            }
            JsonNode body = objectMapper.readTree(response.body());
            boolean available = "ok".equals(body.path("status").asText());
            if (!available) {
                return downHealth(config);
            }
            return new MatteHealth(
                    true,
                    config.getEngine(),
                    "up",
                    body.path("qualityReady").asBoolean(false),
                    body.path("qualityEngine").asText("")
            );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return downHealth(config);
        } catch (Exception exception) {
            log.debug("本机视觉服务健康检查失败: {}", exception.getClass().getSimpleName());
            return downHealth(config);
        }
    }

    private ServiceReply sendLocal(
            LocalOperation operation,
            ValidatedImage input,
            AppProperties.Matting config) {
        if (!permits.tryAcquire()) {
            throw BizException.of(operation.busyCode(), operation.busyMessage());
        }
        try {
            MultipartBody multipart = buildMultipart(input.bytes(), input.kind());
            HttpRequest request = HttpRequest.newBuilder(serviceUri(operation.path(), config, operation))
                    .timeout(Duration.ofMillis(timeout(config.getRequestTimeoutMs())))
                    .header("Accept", operation.accept())
                    .header("Content-Type", "multipart/form-data; boundary=" + multipart.boundary())
                    .POST(HttpRequest.BodyPublishers.ofByteArray(multipart.bytes()))
                    .build();

            HttpResponse<InputStream> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofInputStream());
            long responseLimit = operation == LocalOperation.QUALITY
                    ? Math.min(config.getMaxResponseBytes(), QUALITY_MAX_RESPONSE_BYTES)
                    : config.getMaxResponseBytes();
            byte[] body = readLimited(response.body(), responseLimit, operation);
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            String mattingEngine = response.headers().firstValue("X-Matting-Engine").orElse("");
            return new ServiceReply(response.statusCode(), contentType, mattingEngine, body);
        } catch (HttpTimeoutException exception) {
            throw BizException.of(operation.timeoutCode(), operation.timeoutMessage());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw BizException.of(operation.unavailableCode(), operation.interruptedMessage());
        } catch (IOException exception) {
            log.warn("本机{}服务不可达: {}", operation.displayName(), exception.getClass().getSimpleName());
            throw BizException.of(operation.unavailableCode(), operation.unavailableMessage());
        } finally {
            permits.release();
        }
    }

    private ValidatedImage readAndValidate(
            MultipartFile file,
            AppProperties.Matting config,
            String emptyMessage) {
        if (file == null || file.isEmpty()) {
            throw BizException.of(ErrorCodes.FILE_INVALID, emptyMessage);
        }
        if (file.getSize() > config.getMaxFileBytes()) {
            throw BizException.of(ErrorCodes.FILE_INVALID,
                    "图片不能超过 " + formatSize(config.getMaxFileBytes()));
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException exception) {
            throw BizException.of(ErrorCodes.FILE_INVALID, "图片读取失败，请重新选择");
        }
        if (bytes.length > config.getMaxFileBytes()) {
            throw BizException.of(ErrorCodes.FILE_INVALID,
                    "图片不能超过 " + formatSize(config.getMaxFileBytes()));
        }
        ImageKind kind = detectImageKind(bytes);
        if (kind == null) {
            throw BizException.of(ErrorCodes.FILE_INVALID, "仅支持 JPG、PNG、WebP 图片");
        }
        return new ValidatedImage(bytes, kind);
    }

    private PhotoQualityResult parseQuality(byte[] body) {
        try {
            return objectMapper.readValue(new String(body, StandardCharsets.UTF_8), PhotoQualityResult.class);
        } catch (Exception exception) {
            log.warn("本机质检服务返回了无法解析的结果: {}", exception.getClass().getSimpleName());
            throw BizException.of(ErrorCodes.QUALITY_FAILED, "质检结果格式异常");
        }
    }

    private void validateQuality(PhotoQualityResult result) {
        boolean valid = result != null
                && result.faceCount() >= 0
                && result.faceCount() <= 100
                && result.multiFace() == (result.faceCount() > 1)
                && Double.isFinite(result.blurScore())
                && result.blurScore() >= 0
                && result.sharpness() != null
                && QUALITY_SHARPNESS.contains(result.sharpness())
                && Double.isFinite(result.brightness())
                && result.brightness() >= 0
                && result.brightness() <= 255
                && result.exposure() != null
                && QUALITY_EXPOSURE.contains(result.exposure())
                && (result.pose() == null || QUALITY_POSES.contains(result.pose()))
                && (result.frontal() == null || result.frontal() == "frontal".equals(result.pose()))
                && (result.yaw() == null || (Double.isFinite(result.yaw()) && result.yaw() >= 0 && result.yaw() <= 1))
                && (result.roll() == null || (Double.isFinite(result.roll()) && result.roll() >= 0 && result.roll() <= 90))
                && (result.pitch() == null || (Double.isFinite(result.pitch())
                        && result.pitch() >= -0.5 && result.pitch() <= 1.5))
                && result.issues() != null
                && result.issues().stream().allMatch(issue -> issue != null && QUALITY_ISSUES.contains(issue))
                && result.passed() == result.issues().isEmpty()
                && result.width() > 0
                && result.width() <= 20000
                && result.height() > 0
                && result.height() <= 20000;
        if (!valid) {
            log.warn("本机质检服务返回了不合法的指标字段");
            throw BizException.of(ErrorCodes.QUALITY_FAILED, "质检结果字段异常");
        }
    }

    private MatteHealth downHealth(AppProperties.Matting config) {
        return new MatteHealth(false, config.getEngine(), "down", false, "");
    }

    private ImageKind detectImageKind(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return new ImageKind("image/jpeg", "jpg");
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
            return new ImageKind("image/png", "png");
        }
        if (bytes.length >= 12
                && "RIFF".equals(new String(bytes, 0, 4, StandardCharsets.US_ASCII))
                && "WEBP".equals(new String(bytes, 8, 4, StandardCharsets.US_ASCII))) {
            return new ImageKind("image/webp", "webp");
        }
        return null;
    }

    private MultipartBody buildMultipart(byte[] original, ImageKind kind) {
        String boundary = "----PhotoshotVision" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream output = new ByteArrayOutputStream(original.length + 512);
        writeAscii(output, "--" + boundary + "\r\n");
        writeAscii(output, "Content-Disposition: form-data; name=\"file\"; filename=\"photo."
                + kind.extension() + "\"\r\n");
        writeAscii(output, "Content-Type: " + kind.mimeType() + "\r\n\r\n");
        output.writeBytes(original);
        writeAscii(output, "\r\n--" + boundary + "--\r\n");
        return new MultipartBody(boundary, output.toByteArray());
    }

    private void writeAscii(ByteArrayOutputStream output, String text) {
        output.writeBytes(text.getBytes(StandardCharsets.US_ASCII));
    }

    private byte[] readLimited(InputStream stream, long limit, LocalOperation operation) throws IOException {
        try (InputStream input = stream) {
            int maxRead = (int) Math.min(Integer.MAX_VALUE - 8L, limit + 1);
            byte[] data = input.readNBytes(maxRead);
            if (data.length > limit) {
                throw BizException.of(operation.failedCode(), operation.resultTooLargeMessage());
            }
            if (data.length == 0) {
                throw BizException.of(operation.failedCode(), operation.emptyResultMessage());
            }
            return data;
        }
    }

    private Dimensions parsePng(byte[] bytes) {
        boolean signature = bytes.length >= 33
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 0x50
                && bytes[2] == 0x4E
                && bytes[3] == 0x47
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A;
        boolean header = bytes.length >= 16
                && bytes[12] == 'I'
                && bytes[13] == 'H'
                && bytes[14] == 'D'
                && bytes[15] == 'R';
        if (!signature || !header) {
            throw BizException.of(ErrorCodes.MATTE_FAILED, "抠图结果不是有效的 PNG 图片");
        }
        int width = readInt(bytes, 16);
        int height = readInt(bytes, 20);
        if (width <= 0 || height <= 0 || width > 8192 || height > 8192) {
            throw BizException.of(ErrorCodes.MATTE_FAILED, "抠图结果尺寸异常");
        }
        return new Dimensions(width, height);
    }

    private int readInt(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 24)
                | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8)
                | (bytes[offset + 3] & 0xFF);
    }

    private URI serviceUri(String path, AppProperties.Matting config, LocalOperation operation) {
        String baseUrl = config.getBaseUrl();
        if (!StringUtils.hasText(baseUrl)) {
            if (operation != null) {
                throw BizException.of(operation.unavailableCode(), operation.addressMissingMessage());
            }
            return URI.create("http://127.0.0.1:5001/health");
        }
        try {
            return URI.create(baseUrl.trim().replaceAll("/+$", "") + path);
        } catch (IllegalArgumentException exception) {
            if (operation != null) {
                throw BizException.of(operation.unavailableCode(), operation.addressInvalidMessage());
            }
            throw exception;
        }
    }

    private int timeout(int configured) {
        return Math.max(100, configured);
    }

    private String formatSize(long bytes) {
        double megabytes = bytes / (1024.0 * 1024.0);
        if (Math.abs(megabytes - Math.rint(megabytes)) < 0.01) {
            return String.format(Locale.ROOT, "%.0fMB", megabytes);
        }
        return String.format(Locale.ROOT, "%.1fMB", megabytes);
    }

    private enum LocalOperation {
        MATTE("/matte", "image/png", "抠图",
                ErrorCodes.MATTE_SERVICE_UNAVAILABLE, ErrorCodes.MATTE_FAILED,
                ErrorCodes.MATTE_SERVICE_BUSY, ErrorCodes.MATTE_TIMEOUT),
        QUALITY("/quality", "application/json", "质检",
                ErrorCodes.QUALITY_SERVICE_UNAVAILABLE, ErrorCodes.QUALITY_FAILED,
                ErrorCodes.QUALITY_SERVICE_BUSY, ErrorCodes.QUALITY_TIMEOUT);

        private final String path;
        private final String accept;
        private final String displayName;
        private final int unavailableCode;
        private final int failedCode;
        private final int busyCode;
        private final int timeoutCode;

        LocalOperation(String path, String accept, String displayName,
                       int unavailableCode, int failedCode, int busyCode, int timeoutCode) {
            this.path = path;
            this.accept = accept;
            this.displayName = displayName;
            this.unavailableCode = unavailableCode;
            this.failedCode = failedCode;
            this.busyCode = busyCode;
            this.timeoutCode = timeoutCode;
        }

        String path() {
            return path;
        }

        String accept() {
            return accept;
        }

        String displayName() {
            return displayName;
        }

        int unavailableCode() {
            return unavailableCode;
        }

        int failedCode() {
            return failedCode;
        }

        int busyCode() {
            return busyCode;
        }

        int timeoutCode() {
            return timeoutCode;
        }

        String emptySubject() {
            return "请选择要" + displayName + "的照片";
        }

        String unavailableMessage() {
            return "本机" + displayName + "服务未启动或不可达";
        }

        String interruptedMessage() {
            return "本机" + displayName + "服务请求被中断";
        }

        String busyMessage() {
            return "本机" + displayName + "服务繁忙，请稍后重试";
        }

        String timeoutMessage() {
            return "本机" + displayName + "服务响应超时，请稍后重试";
        }

        String resultTooLargeMessage() {
            return displayName + "结果过大，请缩小照片后重试";
        }

        String emptyResultMessage() {
            return displayName + "服务返回了空结果";
        }

        String addressMissingMessage() {
            return "本机" + displayName + "服务地址未配置";
        }

        String addressInvalidMessage() {
            return "本机" + displayName + "服务地址配置无效";
        }
    }

    private record ServiceReply(int statusCode, String contentType, String mattingEngine, byte[] body) {
    }

    private record ValidatedImage(byte[] bytes, ImageKind kind) {
    }

    private record ImageKind(String mimeType, String extension) {
    }

    private record MultipartBody(String boundary, byte[] bytes) {
    }

    private record Dimensions(int width, int height) {
    }
}

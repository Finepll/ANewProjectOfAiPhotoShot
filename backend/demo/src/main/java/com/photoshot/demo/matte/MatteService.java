package com.photoshot.demo.matte;

import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.config.AppProperties;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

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
import java.util.UUID;
import java.util.concurrent.Semaphore;

/**
 * 将照片转发给电脑本机的 matting-service，并把透明 PNG 以 Base64 返回小程序。
 *
 * 隐私边界：图片只在 Spring Boot 内存与本地 Python 服务内存中处理，
 * 既不写数据库，也不写入 OSS，也不打印图片内容。
 */
@Slf4j
@Service
public class MatteService {

    private final AppProperties properties;
    private final HttpClient httpClient;
    private final Semaphore permits;

    public MatteService(AppProperties properties) {
        this.properties = properties;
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
        ValidatedImage input = readAndValidate(file, config);

        if (!permits.tryAcquire()) {
            throw BizException.of(ErrorCodes.MATTE_SERVICE_BUSY, "本机抠图服务繁忙，请稍后重试");
        }
        try {
            MultipartBody multipart = buildMultipart(input.bytes(), input.kind());
            HttpRequest request = HttpRequest.newBuilder(serviceUri("/matte", config))
                    .timeout(Duration.ofMillis(timeout(config.getRequestTimeoutMs())))
                    .header("Accept", "image/png")
                    .header("Content-Type", "multipart/form-data; boundary=" + multipart.boundary())
                    .POST(HttpRequest.BodyPublishers.ofByteArray(multipart.bytes()))
                    .build();

            HttpResponse<InputStream> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofInputStream());
            byte[] png = readLimited(response.body(), config.getMaxResponseBytes());
            if (response.statusCode() != 200) {
                log.warn("本机抠图服务返回异常状态: status={}", response.statusCode());
                throw BizException.of(ErrorCodes.MATTE_FAILED, "抠图服务未能处理这张照片");
            }
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            if (!contentType.toLowerCase(Locale.ROOT).startsWith("image/png")) {
                log.warn("本机抠图服务返回了非 PNG 结果: contentType={}", contentType);
                throw BizException.of(ErrorCodes.MATTE_FAILED, "抠图结果格式异常");
            }
            Dimensions dimensions = parsePng(png);
            String engine = response.headers().firstValue("X-Matting-Engine")
                    .filter(StringUtils::hasText)
                    .orElse(config.getEngine());
            return new MatteResult(
                    Base64.getEncoder().encodeToString(png),
                    "image/png",
                    engine,
                    dimensions.width(),
                    dimensions.height(),
                    png.length
            );
        } catch (HttpTimeoutException exception) {
            throw BizException.of(ErrorCodes.MATTE_TIMEOUT, "本机抠图服务响应超时，请稍后重试");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw BizException.of(ErrorCodes.MATTE_SERVICE_UNAVAILABLE, "本机抠图服务请求被中断");
        } catch (IOException exception) {
            log.warn("本机抠图服务不可达: {}", exception.getClass().getSimpleName());
            throw BizException.of(ErrorCodes.MATTE_SERVICE_UNAVAILABLE, "本机抠图服务未启动或不可达");
        } finally {
            permits.release();
        }
    }

    public MatteHealth health() {
        AppProperties.Matting config = properties.getMatting();
        try {
            HttpRequest request = HttpRequest.newBuilder(serviceUri("/health", config))
                    .timeout(Duration.ofMillis(timeout(config.getHealthTimeoutMs())))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            boolean available = response.statusCode() == 200
                    && response.body() != null
                    && response.body().contains("\"status\":\"ok\"");
            return new MatteHealth(available, config.getEngine(), available ? "up" : "down");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new MatteHealth(false, config.getEngine(), "down");
        } catch (Exception exception) {
            log.debug("本机抠图服务健康检查失败: {}", exception.getClass().getSimpleName());
            return new MatteHealth(false, config.getEngine(), "down");
        }
    }

    private ValidatedImage readAndValidate(MultipartFile file, AppProperties.Matting config) {
        if (file == null || file.isEmpty()) {
            throw BizException.of(ErrorCodes.FILE_INVALID, "请选择要抠图的照片");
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
        String boundary = "----PhotoshotMatte" + UUID.randomUUID().toString().replace("-", "");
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

    private byte[] readLimited(InputStream stream, long limit) throws IOException {
        try (InputStream input = stream) {
            int maxRead = (int) Math.min(Integer.MAX_VALUE - 8L, limit + 1);
            byte[] data = input.readNBytes(maxRead);
            if (data.length > limit) {
                throw BizException.of(ErrorCodes.MATTE_FAILED, "抠图结果过大，请缩小照片后重试");
            }
            if (data.length == 0) {
                throw BizException.of(ErrorCodes.MATTE_FAILED, "抠图服务返回了空结果");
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

    private URI serviceUri(String path, AppProperties.Matting config) {
        String baseUrl = config.getBaseUrl();
        if (!StringUtils.hasText(baseUrl)) {
            throw BizException.of(ErrorCodes.MATTE_SERVICE_UNAVAILABLE, "本机抠图服务地址未配置");
        }
        try {
            return URI.create(baseUrl.trim().replaceAll("/+$", "") + path);
        } catch (IllegalArgumentException exception) {
            throw BizException.of(ErrorCodes.MATTE_SERVICE_UNAVAILABLE, "本机抠图服务地址配置无效");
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

    private record ValidatedImage(byte[] bytes, ImageKind kind) {
    }

    private record ImageKind(String mimeType, String extension) {
    }

    private record MultipartBody(String boundary, byte[] bytes) {
    }

    private record Dimensions(int width, int height) {
    }
}

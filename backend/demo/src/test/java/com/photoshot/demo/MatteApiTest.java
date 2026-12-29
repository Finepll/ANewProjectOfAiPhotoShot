package com.photoshot.demo;

import com.photoshot.demo.support.ApiTestBase;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 本地视觉代理集成测试：真实 HTTP 请求经 Spring Boot 发到本地假视觉服务。
 * 覆盖抠图 / 质检成功、登录要求、格式与大小校验、上游异常、超时、断连、健康检查与不落库约束。
 */
class MatteApiTest extends ApiTestBase {

    private enum Mode {
        OK,
        UPSTREAM_ERROR,
        INVALID_PNG,
        SLOW,
        CLOSE,
        HEALTH_DOWN
    }

    private enum QualityMode {
        OK,
        UPSTREAM_ERROR,
        INVALID_JSON,
        BAD_METRICS,
        SLOW,
        CLOSE
    }

    private static final AtomicReference<Mode> MODE = new AtomicReference<>(Mode.OK);
    private static final AtomicInteger CALLS = new AtomicInteger();
    private static final AtomicReference<String> LAST_BODY = new AtomicReference<>("");
    private static final AtomicReference<QualityMode> QUALITY_MODE =
            new AtomicReference<>(QualityMode.OK);
    private static final AtomicInteger QUALITY_CALLS = new AtomicInteger();
    private static final AtomicReference<String> LAST_QUALITY_BODY = new AtomicReference<>("");
    private static final byte[] STUB_PNG = samplePng();
    private static final HttpServer STUB = startStub();

    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void mattingProperties(DynamicPropertyRegistry registry) {
        registry.add("app.matting.base-url",
                () -> "http://127.0.0.1:" + STUB.getAddress().getPort());
        registry.add("app.matting.max-file-bytes", () -> String.valueOf(1024 * 1024));
        registry.add("app.matting.connect-timeout-ms", () -> "500");
        registry.add("app.matting.request-timeout-ms", () -> "500");
    }

    @AfterAll
    static void stopStub() {
        STUB.stop(0);
    }

    @Test
    void matte_proxies_rgba_png_without_writing_oss_or_database() {
        String token = loginAndGetToken(newPhone());
        long ossBefore = count("SELECT COUNT(*) FROM app_oss_object");
        long consentBefore = count("SELECT COUNT(*) FROM app_user_consent");
        MODE.set(Mode.OK);
        CALLS.set(0);

        ApiResponse response = postMultipart("/api/ai/matte", token,
                "file", "photo.jpg", "image/jpeg", jpegBytes());

        assertThat(response.code()).isZero();
        assertThat(response.data().path("mimeType").asText()).isEqualTo("image/png");
        assertThat(response.data().path("engine").asText()).isEqualTo("u2net_human_seg");
        assertThat(response.data().path("width").asInt()).isEqualTo(2);
        assertThat(response.data().path("height").asInt()).isEqualTo(2);
        byte[] png = Base64.getDecoder().decode(response.data().path("imageBase64").asText());
        assertThat(png).startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A);
        assertThat(CALLS.get()).isEqualTo(1);
        assertThat(LAST_BODY.get())
                .contains("name=\"file\"")
                .contains("filename=\"photo.jpg\"")
                .contains("fake-jpeg-source");
        assertThat(count("SELECT COUNT(*) FROM app_oss_object")).isEqualTo(ossBefore);
        assertThat(count("SELECT COUNT(*) FROM app_user_consent")).isEqualTo(consentBefore);
    }

    @Test
    void matte_requires_login_and_rejects_invalid_files_before_calling_service() {
        MODE.set(Mode.OK);
        CALLS.set(0);

        ApiResponse anonymous = postMultipart("/api/ai/matte", null,
                "file", "photo.jpg", "image/jpeg", jpegBytes());
        assertThat(anonymous.status()).isEqualTo(401);
        assertThat(anonymous.code()).isEqualTo(20001);

        String token = loginAndGetToken(newPhone());
        ApiResponse invalid = postMultipart("/api/ai/matte", token,
                "file", "note.txt", "text/plain", "not-an-image".getBytes(StandardCharsets.UTF_8));
        assertThat(invalid.code()).isEqualTo(60001);
        assertThat(invalid.message()).contains("JPG");

        ApiResponse empty = postMultipart("/api/ai/matte", token,
                "file", "empty.jpg", "image/jpeg", new byte[0]);
        assertThat(empty.code()).isEqualTo(60001);
        assertThat(CALLS.get()).isZero();
    }

    @Test
    void matte_rejects_oversized_file_using_proxy_limit() {
        String token = loginAndGetToken(newPhone());
        MODE.set(Mode.OK);
        CALLS.set(0);
        byte[] oversized = new byte[1024 * 1024 + 1];
        oversized[0] = (byte) 0xFF;
        oversized[1] = (byte) 0xD8;
        oversized[2] = (byte) 0xFF;

        ApiResponse response = postMultipart("/api/ai/matte", token,
                "file", "large.jpg", "image/jpeg", oversized);

        assertThat(response.code()).isEqualTo(60001);
        assertThat(response.message()).contains("1MB");
        assertThat(CALLS.get()).isZero();
    }

    @Test
    void matte_maps_upstream_failures_and_never_returns_raw_upstream_error() {
        String token = loginAndGetToken(newPhone());

        MODE.set(Mode.UPSTREAM_ERROR);
        ApiResponse failed = postMultipart("/api/ai/matte", token,
                "file", "photo.jpg", "image/jpeg", jpegBytes());
        assertThat(failed.code()).isEqualTo(60011);
        assertThat(failed.message()).doesNotContain("fake-upstream-stack");

        MODE.set(Mode.INVALID_PNG);
        ApiResponse invalidPng = postMultipart("/api/ai/matte", token,
                "file", "photo.jpg", "image/jpeg", jpegBytes());
        assertThat(invalidPng.code()).isEqualTo(60011);

        MODE.set(Mode.SLOW);
        ApiResponse timeout = postMultipart("/api/ai/matte", token,
                "file", "photo.jpg", "image/jpeg", jpegBytes());
        assertThat(timeout.code()).isEqualTo(60013);

        MODE.set(Mode.CLOSE);
        ApiResponse unavailable = postMultipart("/api/ai/matte", token,
                "file", "photo.jpg", "image/jpeg", jpegBytes());
        assertThat(unavailable.code()).isEqualTo(60010);
    }

    @Test
    void matte_health_reports_local_service_and_quality_detector_state() {
        String token = loginAndGetToken(newPhone());

        MODE.set(Mode.OK);
        ApiResponse up = get("/api/ai/matte/health", token);
        assertThat(up.code()).isZero();
        assertThat(up.data().path("available").asBoolean()).isTrue();
        assertThat(up.data().path("engine").asText()).isEqualTo("u2net_human_seg");
        assertThat(up.data().path("qualityReady").asBoolean()).isTrue();
        assertThat(up.data().path("qualityEngine").asText()).isEqualTo("opencv-haar-alt2");

        MODE.set(Mode.HEALTH_DOWN);
        ApiResponse down = get("/api/ai/matte/health", token);
        assertThat(down.code()).isZero();
        assertThat(down.data().path("available").asBoolean()).isFalse();
        assertThat(down.data().path("qualityReady").asBoolean()).isFalse();
    }

    @Test
    void quality_returns_real_metrics_without_writing_oss_or_database() {
        String token = loginAndGetToken(newPhone());
        long ossBefore = count("SELECT COUNT(*) FROM app_oss_object");
        long consentBefore = count("SELECT COUNT(*) FROM app_user_consent");
        QUALITY_MODE.set(QualityMode.OK);
        QUALITY_CALLS.set(0);

        ApiResponse response = postMultipart("/api/ai/quality", token,
                "file", "portrait.jpg", "image/jpeg", jpegBytes());

        assertThat(response.code()).isZero();
        assertThat(response.data().path("faceCount").asInt()).isEqualTo(1);
        assertThat(response.data().path("multiFace").asBoolean()).isFalse();
        assertThat(response.data().path("blurScore").asDouble()).isEqualTo(120.8);
        assertThat(response.data().path("sharpness").asText()).isEqualTo("clear");
        assertThat(response.data().path("brightness").asDouble()).isEqualTo(194.5);
        assertThat(response.data().path("exposure").asText()).isEqualTo("normal");
        assertThat(response.data().path("passed").asBoolean()).isTrue();
        assertThat(response.data().path("issues").isArray()).isTrue();
        assertThat(response.data().path("issues")).isEmpty();
        assertThat(response.data().path("width").asInt()).isEqualTo(720);
        assertThat(response.data().path("height").asInt()).isEqualTo(960);
        assertThat(QUALITY_CALLS.get()).isEqualTo(1);
        assertThat(LAST_QUALITY_BODY.get())
                .contains("name=\"file\"")
                .contains("filename=\"photo.jpg\"")
                .contains("fake-jpeg-source");
        assertThat(count("SELECT COUNT(*) FROM app_oss_object")).isEqualTo(ossBefore);
        assertThat(count("SELECT COUNT(*) FROM app_user_consent")).isEqualTo(consentBefore);
    }

    @Test
    void quality_requires_login_and_rejects_invalid_files_before_calling_service() {
        QUALITY_MODE.set(QualityMode.OK);
        QUALITY_CALLS.set(0);

        ApiResponse anonymous = postMultipart("/api/ai/quality", null,
                "file", "portrait.jpg", "image/jpeg", jpegBytes());
        assertThat(anonymous.status()).isEqualTo(401);
        assertThat(anonymous.code()).isEqualTo(20001);

        String token = loginAndGetToken(newPhone());
        ApiResponse invalid = postMultipart("/api/ai/quality", token,
                "file", "note.txt", "text/plain", "not-an-image".getBytes(StandardCharsets.UTF_8));
        assertThat(invalid.code()).isEqualTo(60001);
        assertThat(invalid.message()).contains("JPG");

        ApiResponse empty = postMultipart("/api/ai/quality", token,
                "file", "empty.jpg", "image/jpeg", new byte[0]);
        assertThat(empty.code()).isEqualTo(60001);
        assertThat(QUALITY_CALLS.get()).isZero();
    }

    @Test
    void quality_maps_upstream_failures_and_rejects_invalid_metrics() {
        String token = loginAndGetToken(newPhone());

        QUALITY_MODE.set(QualityMode.UPSTREAM_ERROR);
        ApiResponse failed = postMultipart("/api/ai/quality", token,
                "file", "portrait.jpg", "image/jpeg", jpegBytes());
        assertThat(failed.code()).isEqualTo(60021);
        assertThat(failed.message()).doesNotContain("fake-quality-stack");

        QUALITY_MODE.set(QualityMode.INVALID_JSON);
        ApiResponse invalidJson = postMultipart("/api/ai/quality", token,
                "file", "portrait.jpg", "image/jpeg", jpegBytes());
        assertThat(invalidJson.code()).isEqualTo(60021);

        QUALITY_MODE.set(QualityMode.BAD_METRICS);
        ApiResponse badMetrics = postMultipart("/api/ai/quality", token,
                "file", "portrait.jpg", "image/jpeg", jpegBytes());
        assertThat(badMetrics.code()).isEqualTo(60021);

        QUALITY_MODE.set(QualityMode.SLOW);
        ApiResponse timeout = postMultipart("/api/ai/quality", token,
                "file", "portrait.jpg", "image/jpeg", jpegBytes());
        assertThat(timeout.code()).isEqualTo(60023);

        QUALITY_MODE.set(QualityMode.CLOSE);
        ApiResponse unavailable = postMultipart("/api/ai/quality", token,
                "file", "portrait.jpg", "image/jpeg", jpegBytes());
        assertThat(unavailable.code()).isEqualTo(60020);
    }

    private long count(String sql) {
        Long value = jdbc.queryForObject(sql, Long.class);
        return value == null ? 0L : value;
    }

    private static byte[] jpegBytes() {
        byte[] prefix = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
        byte[] body = "fake-jpeg-source".getBytes(StandardCharsets.US_ASCII);
        byte[] result = new byte[prefix.length + body.length];
        System.arraycopy(prefix, 0, result, 0, prefix.length);
        System.arraycopy(body, 0, result, prefix.length, body.length);
        return result;
    }

    private static byte[] samplePng() {
        try {
            BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, 0x80FF0000);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ImageIO.write(image, "png", output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("无法生成测试 PNG", exception);
        }
    }

    private static HttpServer startStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(Executors.newFixedThreadPool(4, runnable -> {
                Thread thread = new Thread(runnable, "vision-stub");
                thread.setDaemon(true);
                return thread;
            }));
            server.createContext("/health", exchange -> {
                boolean down = MODE.get() == Mode.HEALTH_DOWN;
                String json = "{\"status\":\"" + (down ? "down" : "ok")
                        + "\",\"qualityReady\":" + (!down)
                        + ",\"qualityEngine\":\"opencv-haar-alt2\"}";
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                send(exchange, down ? 503 : 200, "application/json", body);
            });
            server.createContext("/matte", exchange -> {
                CALLS.incrementAndGet();
                byte[] requestBody = exchange.getRequestBody().readAllBytes();
                LAST_BODY.set(new String(requestBody, StandardCharsets.ISO_8859_1));
                Mode mode = MODE.get();
                if (mode == Mode.CLOSE) {
                    exchange.close();
                    return;
                }
                if (mode == Mode.SLOW) {
                    sleepQuietly();
                    send(exchange, 200, "image/png", STUB_PNG);
                    return;
                }
                if (mode == Mode.UPSTREAM_ERROR) {
                    send(exchange, 500, "application/json",
                            "{\"error\":\"fake-upstream-stack\"}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                if (mode == Mode.INVALID_PNG) {
                    send(exchange, 200, "image/png", "not-a-png".getBytes(StandardCharsets.US_ASCII));
                    return;
                }
                exchange.getResponseHeaders().add("X-Matting-Engine", "u2net_human_seg");
                send(exchange, 200, "image/png", STUB_PNG);
            });
            server.createContext("/quality", exchange -> {
                QUALITY_CALLS.incrementAndGet();
                byte[] requestBody = exchange.getRequestBody().readAllBytes();
                LAST_QUALITY_BODY.set(new String(requestBody, StandardCharsets.ISO_8859_1));
                QualityMode mode = QUALITY_MODE.get();
                if (mode == QualityMode.CLOSE) {
                    exchange.close();
                    return;
                }
                if (mode == QualityMode.SLOW) {
                    sleepQuietly();
                    send(exchange, 200, "application/json", validQualityJson());
                    return;
                }
                if (mode == QualityMode.UPSTREAM_ERROR) {
                    send(exchange, 500, "application/json",
                            "{\"error\":\"fake-quality-stack\"}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                if (mode == QualityMode.INVALID_JSON) {
                    send(exchange, 200, "application/json",
                            "not-json".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                if (mode == QualityMode.BAD_METRICS) {
                    send(exchange, 200, "application/json",
                            ("{\"faceCount\":2,\"multiFace\":false,\"blurScore\":120.8,"
                                    + "\"sharpness\":\"clear\",\"brightness\":194.5,"
                                    + "\"exposure\":\"normal\",\"passed\":true,"
                                    + "\"issues\":[],\"width\":720,\"height\":960}")
                                    .getBytes(StandardCharsets.UTF_8));
                    return;
                }
                send(exchange, 200, "application/json", validQualityJson());
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("无法启动假视觉服务", exception);
        }
    }

    private static byte[] validQualityJson() {
        return ("{\"faceCount\":1,\"multiFace\":false,\"blurScore\":120.8,"
                + "\"sharpness\":\"clear\",\"brightness\":194.5,"
                + "\"exposure\":\"normal\",\"passed\":true,"
                + "\"issues\":[],\"width\":720,\"height\":960}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static void sleepQuietly() {
        try {
            Thread.sleep(900);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static void send(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}

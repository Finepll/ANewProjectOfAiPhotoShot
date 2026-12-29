package com.photoshot.demo;

import com.photoshot.demo.cloud.CloudRetentionService;
import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.cloud.PrivateObjectStorage;
import com.photoshot.demo.support.ApiTestBase;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 云端生成链路集成测试：真实 HTTP 接口 + H2 + 本地假 Qwen 服务 + 内存私有存储。
 * 覆盖逐次授权、隐私开关、成功转存、429 重试、失败回滚、取消、越权与 30 天清理。
 */
@Import(CloudApiTest.StorageConfig.class)
class CloudApiTest extends ApiTestBase {

    private enum Mode { OK, RATE_LIMIT_ONCE, FAIL_500, BLOCK }

    private static final byte[] SAMPLE_PNG = samplePng();
    private static final AtomicReference<Mode> MODE = new AtomicReference<>(Mode.OK);
    private static final AtomicInteger CALLS = new AtomicInteger();
    private static final AtomicInteger LIMIT_ONCE = new AtomicInteger(0);
    private static final AtomicReference<CountDownLatch> ENTERED = new AtomicReference<>();
    private static final AtomicReference<CountDownLatch> RELEASE = new AtomicReference<>();
    private static final AtomicReference<String> LAST_BODY = new AtomicReference<>("");
    private static final ExecutorService STUB_EXECUTOR = Executors.newCachedThreadPool();
    private static final HttpServer STUB = startStub();

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private FakePrivateStorage fakeStorage;

    @Autowired
    private CloudRetentionService retentionService;

    @DynamicPropertySource
    static void cloudProperties(DynamicPropertyRegistry registry) {
        registry.add("app.cloud.qwen.api-url",
                () -> "http://127.0.0.1:" + STUB.getAddress().getPort()
                        + "/api/v1/services/aigc/multimodal-generation/generation");
        registry.add("app.cloud.qwen.api-key", () -> "test-qwen-key");
        registry.add("app.cloud.qwen.model", () -> "qwen-image-3.0-pro");
        registry.add("app.cloud.retry-backoff-ms", () -> "10");
        registry.add("app.cloud.max-retries", () -> "2");
        registry.add("app.cloud.request-timeout-ms", () -> "3000");
        registry.add("app.cloud.download-timeout-ms", () -> "2000");
        registry.add("app.cloud.cleanup-initial-delay-ms", () -> "3600000");
        registry.add("app.cloud.cleanup-interval-ms", () -> "3600000");
    }

    @BeforeEach
    void resetStub() {
        MODE.set(Mode.OK);
        CALLS.set(0);
        LIMIT_ONCE.set(0);
        LAST_BODY.set("");
        ENTERED.set(null);
        RELEASE.set(null);
        fakeStorage.clear();
    }

    @AfterAll
    static void stopStub() {
        STUB.stop(0);
        STUB_EXECUTOR.shutdownNow();
    }

    /* ==================== 用例 ==================== */

    @Test
    void requires_explicit_authorization_and_privacy_switch() {
        String token = loginAndGetToken(newPhone());

        ApiResponse notConfirmed = submit(token, "GEN_BACKGROUND", "换成户外背景", "false");
        assertThat(notConfirmed.code()).isEqualTo(50002);

        ApiResponse noPrivacy = submit(token, "GEN_BACKGROUND", "换成户外背景", "true");
        assertThat(noPrivacy.code()).isEqualTo(50002);
        assertThat(noPrivacy.message()).contains("隐私看板");

        enableCloud(token);
        ApiResponse accepted = submit(token, "GEN_BACKGROUND", "换成户外背景", "true");
        assertThat(accepted.code()).isZero();
        String taskNo = accepted.data().path("taskNo").asText();
        JsonNode done = awaitStatus(token, taskNo, 2);
        assertThat(done.path("resultAvailable").asBoolean()).isTrue();
        assertThat(CALLS.get()).isEqualTo(1);
    }

    @Test
    void stores_result_privately_returns_signed_url_and_deletes_input_immediately() {
        String token = loginAndGetToken(newPhone());
        enableCloud(token);
        long userId = userId(token);
        int quotaBefore = quotaBalance(token);

        ApiResponse accepted = submit(token, "GEN_BACKGROUND", "换成户外背景", "true");
        assertThat(accepted.code()).isZero();
        String taskNo = accepted.data().path("taskNo").asText();
        JsonNode done = awaitStatus(token, taskNo, 2);

        assertThat(done.path("resultUrl").asText()).startsWith("https://signed.test/cloud/result/");
        assertThat(done.path("resultExpiresAt").asText()).isNotBlank();
        assertThat(quotaBalance(token)).isEqualTo(quotaBefore - 1);

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM app_cloud_task WHERE task_no = ?", taskNo);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(2);
        assertThat(((Number) row.get("input_deleted")).intValue()).isEqualTo(1);
        assertThat(row.get("input_object_key")).isNull();
        assertThat(row.get("result_object_key")).asString().startsWith("cloud/result/");
        assertThat(row.get("result_fingerprint")).asString().hasSize(64);
        assertThat(row.get("prompt")).asString().contains("保持人物五官");
        assertThat(row.get("quota_flow_no")).asString().startsWith("cloud:deduct:");

        Integer audits = jdbc.queryForObject("SELECT COUNT(*) FROM app_deletion_audit "
                + "WHERE task_no = ? AND object_kind = 'INPUT' AND delete_mode = 'AUTO'", Integer.class, taskNo);
        assertThat(audits).isEqualTo(1);
        Integer traces = jdbc.queryForObject("SELECT COUNT(*) FROM app_cloud_task WHERE task_no = ?", Integer.class,
                taskNo);
        assertThat(traces).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT up_count FROM app_user_privacy WHERE user_id = ?", Integer.class,
                userId)).isEqualTo(1);

        assertThat(fakeStorage.objects.keySet()).anyMatch(key -> key.startsWith("cloud/result/"));
        assertThat(fakeStorage.objects.keySet()).noneMatch(key -> key.startsWith("cloud/input/"));
        assertThat(LAST_BODY.get()).contains("qwen-image-3.0-pro").contains("保持人物五官").contains("https://signed.test/");
    }

    @Test
    void downloads_result_through_backend_and_enforces_owner_and_expiry() throws Exception {
        String token = loginAndGetToken(newPhone());
        enableCloud(token);
        ApiResponse accepted = submit(token, "GEN_BACKGROUND", "换成户外背景", "true");
        assertThat(accepted.code()).isZero();
        String taskNo = accepted.data().path("taskNo").asText();
        awaitStatus(token, taskNo, 2);

        String path = "http://127.0.0.1:" + port + "/api/cloud/tasks/" + taskNo + "/download";
        HttpClient client = HttpClient.newHttpClient();
        HttpResponse<byte[]> ok = client.send(HttpRequest.newBuilder(URI.create(path))
                .header("Authorization", "Bearer " + token).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(ok.statusCode()).isEqualTo(200);
        assertThat(ok.headers().firstValue("Content-Type")).contains("image/png");
        assertThat(ok.body()).isEqualTo(SAMPLE_PNG);

        String otherToken = loginAndGetToken(newPhone());
        HttpResponse<byte[]> foreign = client.send(HttpRequest.newBuilder(URI.create(path))
                .header("Authorization", "Bearer " + otherToken).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(foreign.statusCode()).isEqualTo(404);

        jdbc.update("UPDATE app_cloud_task SET result_expires_at = ? WHERE task_no = ?",
                LocalDateTime.now().minusMinutes(1), taskNo);
        HttpResponse<byte[]> expired = client.send(HttpRequest.newBuilder(URI.create(path))
                .header("Authorization", "Bearer " + token).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(expired.statusCode()).isEqualTo(410);
    }

    @Test
    void image_edit_prompt_allows_pose_and_full_body_changes() {
        String token = loginAndGetToken(newPhone());
        enableCloud(token);

        ApiResponse accepted = submit(token, "IMAGE_EDIT", "把上半身照片改成骑自行车的全身照", "true");
        assertThat(accepted.code()).isZero();
        String taskNo = accepted.data().path("taskNo").asText();
        JsonNode done = awaitStatus(token, taskNo, 2);

        assertThat(done.path("resultAvailable").asBoolean()).isTrue();
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM app_cloud_task WHERE task_no = ?", taskNo);
        assertThat(row.get("prompt")).asString()
                .contains("骑自行车的全身照")
                .contains("扩展为全身照")
                .doesNotContain("姿态一致");
    }

    @Test
    void retries_on_429_and_succeeds() {
        Mode current = Mode.RATE_LIMIT_ONCE;
        MODE.set(current);
        LIMIT_ONCE.set(1);
        String token = loginAndGetToken(newPhone());
        enableCloud(token);

        ApiResponse accepted = submit(token, "STYLE_TRANSFER", "动漫风", "true");
        assertThat(accepted.code()).isZero();
        JsonNode done = awaitStatus(token, accepted.data().path("taskNo").asText(), 2);

        assertThat(done.path("retryCount").asInt()).isEqualTo(1);
        assertThat(CALLS.get()).isEqualTo(2);
    }

    @Test
    void failed_generation_rolls_back_quota_and_cleans_input() {
        MODE.set(Mode.FAIL_500);
        String token = loginAndGetToken(newPhone());
        enableCloud(token);
        int quotaBefore = quotaBalance(token);

        ApiResponse accepted = submit(token, "GEN_BACKGROUND", "换成海边", "true");
        assertThat(accepted.code()).isZero();
        String taskNo = accepted.data().path("taskNo").asText();
        JsonNode failed = awaitStatus(token, taskNo, 3);

        assertThat(failed.path("errorCode").asText()).isEqualTo("QWEN_FAILED");
        assertThat(quotaBalance(token)).isEqualTo(quotaBefore);
        assertThat(fakeStorage.objects).isEmpty();

        Integer inputAudits = jdbc.queryForObject("SELECT COUNT(*) FROM app_deletion_audit "
                + "WHERE task_no = ? AND object_kind = 'INPUT'", Integer.class, taskNo);
        assertThat(inputAudits).isEqualTo(1);
        Integer active = jdbc.queryForObject("SELECT COUNT(*) FROM app_cloud_task WHERE task_no = ? "
                + "AND status IN (0, 1)", Integer.class, taskNo);
        assertThat(active).isZero();
    }

    @Test
    void cancelling_processing_task_rolls_back_quota_and_cleans_up() throws Exception {
        MODE.set(Mode.BLOCK);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ENTERED.set(entered);
        RELEASE.set(release);

        String token = loginAndGetToken(newPhone());
        enableCloud(token);
        int quotaBefore = quotaBalance(token);

        ApiResponse accepted = submit(token, "TRY_ON", "换成正装", "true");
        assertThat(accepted.code()).isZero();
        String taskNo = accepted.data().path("taskNo").asText();
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        ApiResponse cancelled = post("/api/cloud/tasks/" + taskNo + "/cancel", token, Map.of());
        assertThat(cancelled.code()).isZero();
        assertThat(cancelled.data().path("status").asInt()).isEqualTo(4);

        release.countDown();
        waitUntil(() -> jdbc.queryForObject("SELECT COUNT(*) FROM app_cloud_task WHERE task_no = ? "
                + "AND input_deleted = 1", Integer.class, taskNo) == 1);
        assertThat(quotaBalance(token)).isEqualTo(quotaBefore);
        assertThat(fakeStorage.objects.keySet()).noneMatch(key -> key.startsWith("cloud/result/"));
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM app_cloud_task WHERE task_no = ?", taskNo);
        assertThat(((Number) row.get("status")).intValue()).isEqualTo(4);
    }

    @Test
    void retention_cleanup_deletes_expired_result_and_writes_audit() {
        String token = loginAndGetToken(newPhone());
        enableCloud(token);
        ApiResponse accepted = submit(token, "GEN_BACKGROUND", "换成办公室", "true");
        String taskNo = accepted.data().path("taskNo").asText();
        awaitStatus(token, taskNo, 2);
        assertThat(fakeStorage.objects.keySet()).anyMatch(key -> key.startsWith("cloud/result/"));

        jdbc.update("UPDATE app_cloud_task SET result_expires_at = DATEADD('MINUTE', -5, CURRENT_TIMESTAMP) "
                + "WHERE task_no = ?", taskNo);
        int deleted = retentionService.cleanupExpiredResults();
        assertThat(deleted).isGreaterThanOrEqualTo(1);

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM app_cloud_task WHERE task_no = ?", taskNo);
        assertThat(((Number) row.get("result_deleted")).intValue()).isEqualTo(1);
        assertThat(row.get("result_object_key")).isNull();
        Integer resultAudits = jdbc.queryForObject("SELECT COUNT(*) FROM app_deletion_audit "
                + "WHERE task_no = ? AND object_kind = 'RESULT'", Integer.class, taskNo);
        assertThat(resultAudits).isEqualTo(1);
        assertThat(fakeStorage.objects).isEmpty();

        JsonNode view = get("/api/cloud/tasks/" + taskNo, token).data();
        assertThat(view.path("resultAvailable").asBoolean()).isFalse();
        assertThat(view.has("resultUrl")).isFalse();
    }

    @Test
    void cannot_read_or_cancel_another_users_task() {
        String owner = loginAndGetToken(newPhone());
        enableCloud(owner);
        ApiResponse accepted = submit(owner, "GEN_BACKGROUND", "换背景", "true");
        String taskNo = accepted.data().path("taskNo").asText();
        awaitStatus(owner, taskNo, 2);

        String stranger = loginAndGetToken(newPhone());
        assertThat(get("/api/cloud/tasks/" + taskNo, stranger).code()).isEqualTo(50004);
        assertThat(post("/api/cloud/tasks/" + taskNo + "/cancel", stranger, Map.of()).code()).isEqualTo(50004);
        assertThat(get("/api/cloud/tasks/" + taskNo, null).code()).isEqualTo(20001);
    }

    @Test
    void rejects_unsupported_capability_and_bad_file() {
        String token = loginAndGetToken(newPhone());
        enableCloud(token);
        assertThat(submit(token, "REMOVE_WATERMARK", "去水印", "true").code()).isEqualTo(10001);

        Map<String, String> fields = baseFields("GEN_BACKGROUND", "换背景", "true");
        ApiResponse badFile = postMultipart("/api/cloud/tasks", token, fields, "file", "face.png",
                "image/png", "not-an-image".getBytes(StandardCharsets.UTF_8));
        assertThat(badFile.code()).isEqualTo(60001);
        assertThat(quotaBalance(token)).isEqualTo(5);
    }

    /* ==================== 工具 ==================== */

    private Map<String, String> baseFields(String capability, String prompt, String authorized) {
        Map<String, String> fields = new HashMap<>();
        fields.put("capability", capability);
        fields.put("prompt", prompt);
        fields.put("paramsJson", "{\"scene\":\"OUTDOOR\"}");
        fields.put("authScope", "本次授权上传 1 张图片用于云端生成");
        fields.put("authorized", authorized);
        return fields;
    }

    private ApiResponse submit(String token, String capability, String prompt, String authorized) {
        return postMultipart("/api/cloud/tasks", token, baseFields(capability, prompt, authorized),
                "file", "face.png", "image/png", SAMPLE_PNG);
    }

    private void enableCloud(String token) {
        ApiResponse response = put("/api/user/auth/privacy", token, Map.of("cloudAllowed", 1));
        assertThat(response.code()).isZero();
    }

    private long userId(String token) {
        return get("/api/user/auth/me", token).data().path("id").asLong();
    }

    private int quotaBalance(String token) {
        return get("/api/user/auth/me", token).data().path("quotaBalance").asInt();
    }

    private JsonNode awaitStatus(String token, String taskNo, int expectedStatus) {
        AtomicReference<JsonNode> last = new AtomicReference<>();
        waitUntil(() -> {
            ApiResponse response = get("/api/cloud/tasks/" + taskNo, token);
            if (response.code() != 0) {
                return false;
            }
            last.set(response.data());
            return response.data().path("status").asInt() == expectedStatus
                    || (expectedStatus != 3 && response.data().path("status").asInt() == 3);
        });
        JsonNode node = last.get();
        assertThat(node).isNotNull();
        assertThat(node.path("status").asInt()).isEqualTo(expectedStatus);
        return node;
    }

    private void waitUntil(java.util.function.BooleanSupplier condition) {
        long deadline = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("等待被中断");
            }
        }
        throw new AssertionError("等待任务状态超时");
    }

    private static byte[] samplePng() {
        try {
            BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ImageIO.write(image, "png", output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static HttpServer startStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(STUB_EXECUTOR);
            server.createContext("/api/v1/services/aigc/multimodal-generation/generation", exchange -> {
                CALLS.incrementAndGet();
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                LAST_BODY.set(body);
                Mode mode = MODE.get();
                if (mode == Mode.FAIL_500) {
                    respond(exchange, 500, "{\"code\":\"InternalError\",\"message\":\"stub failure\"}");
                    return;
                }
                if (mode == Mode.RATE_LIMIT_ONCE && LIMIT_ONCE.getAndDecrement() > 0) {
                    respond(exchange, 429, "{\"code\":\"Throttling\",\"message\":\"stub limit\"}");
                    return;
                }
                if (mode == Mode.BLOCK) {
                    CountDownLatch entered = ENTERED.get();
                    CountDownLatch release = RELEASE.get();
                    if (entered != null) {
                        entered.countDown();
                    }
                    if (release != null) {
                        try {
                            release.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                        }
                    }
                }
                int port = STUB.getAddress().getPort();
                String json = "{\"request_id\":\"stub-req\",\"output\":{\"choices\":[{\"message\":{"
                        + "\"content\":[{\"type\":\"image\",\"image\":\"http://127.0.0.1:" + port
                        + "/result.png\"}],\"role\":\"assistant\"},\"finish_reason\":\"stop\"}],"
                        + "\"rewrite_status\":\"success\"}}";
                respond(exchange, 200, json);
            });
            server.createContext("/result.png", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "image/png");
                exchange.sendResponseHeaders(200, SAMPLE_PNG.length);
                exchange.getResponseBody().write(SAMPLE_PNG);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("启动假 Qwen 服务失败", exception);
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    /* ==================== 测试替身 ==================== */

    @TestConfiguration
    static class StorageConfig {
        @Bean
        @Primary
        FakePrivateStorage fakePrivateStorage() {
            return new FakePrivateStorage();
        }
    }

    static class FakePrivateStorage implements PrivateObjectStorage {

        final Map<String, byte[]> objects = new ConcurrentHashMap<>();
        final List<String> deleted = new ArrayList<>();
        private final AtomicInteger sequence = new AtomicInteger();

        void clear() {
            objects.clear();
            deleted.clear();
            sequence.set(0);
        }

        @Override
        public boolean configured() {
            return true;
        }

        @Override
        public String bucket() {
            return "fake-private-bucket";
        }

        @Override
        public StoredObject putInput(String taskNo, byte[] bytes, String contentType, String extension, long userId) {
            return store("cloud/input/" + taskNo + "-" + sequence.incrementAndGet() + "." + extension,
                    bytes, contentType);
        }

        @Override
        public StoredObject putResult(String taskNo, byte[] bytes, String contentType, String extension, long userId) {
            return store("cloud/result/" + taskNo + "-" + sequence.incrementAndGet() + "." + extension,
                    bytes, contentType);
        }

        private StoredObject store(String key, byte[] bytes, String contentType) {
            objects.put(key, bytes);
            return new StoredObject(bucket(), key, "https://private.invalid/" + key, contentType, bytes.length,
                    sha256(bytes), "etag");
        }

        @Override
        public void delete(String objectKey) {
            deleted.add(objectKey);
            objects.remove(objectKey);
        }

        @Override
        public byte[] getObject(String objectKey) {
            byte[] bytes = objects.get(objectKey);
            if (bytes == null) {
                throw BizException.of(ErrorCodes.CLOUD_TASK_STATE_INVALID, "结果已过期或已被清理");
            }
            return bytes;
        }

        @Override
        public String signedGetUrl(String objectKey, int expireSeconds) {
            return "https://signed.test/" + objectKey + "?expires=" + expireSeconds;
        }

        private String sha256(byte[] bytes) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        }
    }
}

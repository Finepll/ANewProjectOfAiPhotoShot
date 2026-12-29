package com.photoshot.demo;

import com.photoshot.demo.support.ApiTestBase;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** 文本规划的大模型链路：用本地 OpenAI 兼容桩验证请求协议、LLM 来源标识与非法输出降级。 */
class PlanLlmApiTest extends ApiTestBase {

    private static final AtomicReference<String> MODE = new AtomicReference<>("VALID");
    private static final AtomicReference<String> LAST_BODY = new AtomicReference<>("");
    private static final AtomicReference<String> LAST_AUTH = new AtomicReference<>("");
    private static final HttpServer STUB = startStub();

    @DynamicPropertySource
    static void llmProperties(DynamicPropertyRegistry registry) {
        registry.add("llm.base-url", () -> "http://127.0.0.1:" + STUB.getAddress().getPort());
        registry.add("llm.model", () -> "test-planner");
        registry.add("llm.api-key", () -> "test-key");
        registry.add("llm.timeout-ms", () -> "1000");
    }

    @AfterAll
    static void stopStub() {
        STUB.stop(0);
    }

    @Test
    void plan_uses_llm_when_configured_and_returns_validated_steps() {
        MODE.set("VALID");
        LAST_BODY.set("");
        LAST_AUTH.set("");
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token, Map.of("text", "冷一点，再贴一个贴纸"));

        assertThat(response.code()).isZero();
        assertThat(response.data().path("source").asText()).isEqualTo("LLM");
        assertThat(response.data().path("steps").size()).isEqualTo(2);
        assertThat(response.data().path("steps").get(0).path("capability").asText()).isEqualTo("LUT_FILTER");
        assertThat(response.data().path("steps").get(0).path("params").path("preset").asText()).isEqualTo("COOL");
        assertThat(response.data().path("steps").get(1).path("capability").asText()).isEqualTo("STICKER");
        assertThat(LAST_AUTH.get()).isEqualTo("Bearer test-key");
        assertThat(LAST_BODY.get())
                .contains("\"model\":\"test-planner\"")
                .contains("\"messages\"");
    }

    @Test
    void plan_accepts_llm_image_edit_steps() {
        MODE.set("IMAGE_EDIT");
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token,
                Map.of("text", "把上半身照片改成骑自行车的全身照"));

        assertThat(response.code()).isZero();
        assertThat(response.data().path("source").asText()).isEqualTo("LLM");
        assertThat(response.data().path("needsClarification").asBoolean()).isFalse();
        assertThat(response.data().path("steps").get(1).path("capability").asText())
                .isEqualTo("IMAGE_EDIT");
    }

    @Test
    void plan_overrides_llm_refusal_when_rule_finds_concrete_edit() {
        MODE.set("REFUSE_IMAGE_EDIT");
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token,
                Map.of("text", "要骑着自行车的，衣服还是这套，下半身要波点裙"));

        assertThat(response.code()).isZero();
        assertThat(response.data().path("source").asText()).isEqualTo("RULE");
        assertThat(response.data().path("needsClarification").asBoolean()).isFalse();
        assertThat(response.data().path("steps").get(1).path("capability").asText())
                .isEqualTo("IMAGE_EDIT");
    }

    @Test
    void plan_overrides_llm_style_pack_misclassification_for_clothing_recolor() {
        MODE.set("STYLE_OUTLINE");
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token,
                Map.of("text", "把红衣变成藏蓝色，加白金色描边"));

        assertThat(response.code()).isZero();
        assertThat(response.data().path("source").asText()).isEqualTo("RULE");
        assertThat(response.data().path("needsClarification").asBoolean()).isFalse();
        assertThat(response.data().path("steps").toString())
                .contains("IMAGE_EDIT")
                .doesNotContain("LUT_FILTER")
                .doesNotContain("STYLE_TRANSFER");
        assertThat(response.data().path("estimatedCost").asInt()).isEqualTo(1);
    }

    @Test
    void plan_falls_back_to_rule_when_llm_returns_forbidden_capability() {
        MODE.set("FORBIDDEN");
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token, Map.of("text", "背景虚化"));

        assertThat(response.code()).isZero();
        assertThat(response.data().path("source").asText()).isEqualTo("RULE");
        assertThat(response.data().path("steps").toString()).contains("BLUR").doesNotContain("FACE_SWAP");
    }

    @Test
    void plan_drops_lut_style_pack_when_llm_mixes_it_with_image_edit() {
        MODE.set("MIXED_STYLE_EDIT");
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token,
                Map.of("text", "把红衣变成藏蓝色，加白金色描边"));

        assertThat(response.code()).isZero();
        assertThat(response.data().path("source").asText()).isEqualTo("RULE");
        assertThat(response.data().path("steps").toString())
                .contains("IMAGE_EDIT")
                .doesNotContain("LUT_FILTER");
    }

    private static HttpServer startStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/chat/completions", exchange -> {
                LAST_AUTH.set(exchange.getRequestHeaders().getFirst("Authorization"));
                LAST_BODY.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                String content = "FORBIDDEN".equals(MODE.get())
                        ? "{\"intent\":\"UNKNOWN\",\"confidence\":0.9,\"needsClarification\":true,"
                        + "\"clarifyQuestion\":null,\"steps\":[{\"stepId\":\"s1\",\"capability\":\"FACE_SWAP\","
                        + "\"execution\":\"CLOUD\",\"params\":{},\"dependsOn\":[],\"required\":true}],"
                        + "\"explain\":\"bad\"}"
                        : "REFUSE_IMAGE_EDIT".equals(MODE.get())
                        ? "{\"intent\":\"UNKNOWN\",\"confidence\":0.9,\"needsClarification\":true,"
                        + "\"clarifyQuestion\":\"虚拟试衣功能不支持，无法更换下半身服饰。\","
                        + "\"steps\":[],\"explain\":\"涉及虚拟试衣，不在支持范围内。\"}"
                        : "STYLE_OUTLINE".equals(MODE.get())
                        ? "{\"intent\":\"STYLE\",\"confidence\":0.85,\"needsClarification\":false,"
                        + "\"clarifyQuestion\":null,\"steps\":[{\"stepId\":\"s1\",\"capability\":\"FACE_DETECT\","
                        + "\"execution\":\"DEVICE\",\"params\":{\"maxFaces\":1},\"dependsOn\":[],\"required\":true},"
                        + "{\"stepId\":\"s2\",\"capability\":\"LUT_FILTER\",\"execution\":\"DEVICE\","
                        + "\"params\":{\"preset\":\"COOL\"},\"dependsOn\":[\"s1\"],\"required\":true},"
                        + "{\"stepId\":\"s3\",\"capability\":\"LUT_FILTER\",\"execution\":\"DEVICE\","
                        + "\"params\":{\"preset\":\"OUTLINE\"},\"dependsOn\":[\"s1\"],\"required\":true}],"
                        + "\"explain\":\"使用设备端调色与描边滤镜。\"}"
                        : "MIXED_STYLE_EDIT".equals(MODE.get())
                        ? "{\"intent\":\"COMPOSITE\",\"confidence\":0.85,\"needsClarification\":false,"
                        + "\"clarifyQuestion\":null,\"steps\":[{\"stepId\":\"s1\",\"capability\":\"FACE_DETECT\","
                        + "\"execution\":\"DEVICE\",\"params\":{\"maxFaces\":1},\"dependsOn\":[],\"required\":true},"
                        + "{\"stepId\":\"s2\",\"capability\":\"IMAGE_EDIT\",\"execution\":\"CLOUD\","
                        + "\"params\":{},\"dependsOn\":[\"s1\"],\"required\":true},"
                        + "{\"stepId\":\"s3\",\"capability\":\"LUT_FILTER\",\"execution\":\"DEVICE\","
                        + "\"params\":{\"preset\":\"OUTLINE\"},\"dependsOn\":[\"s1\"],\"required\":true}],"
                        + "\"explain\":\"换衣加描边风格包。\"}"
                        : "IMAGE_EDIT".equals(MODE.get())
                        ? "{\"intent\":\"COMPOSITE\",\"confidence\":0.9,\"needsClarification\":false,"
                        + "\"clarifyQuestion\":null,\"steps\":[{\"stepId\":\"s1\",\"capability\":\"FACE_DETECT\","
                        + "\"execution\":\"DEVICE\",\"params\":{\"maxFaces\":1},\"dependsOn\":[],\"required\":true},"
                        + "{\"stepId\":\"s2\",\"capability\":\"IMAGE_EDIT\",\"execution\":\"CLOUD\","
                        + "\"params\":{},\"dependsOn\":[\"s1\"],\"required\":true}],\"explain\":\"扩展为全身场景\"}"
                        : "{\"intent\":\"STUDIO\",\"confidence\":0.92,\"needsClarification\":false,"
                        + "\"clarifyQuestion\":null,\"steps\":[{\"stepId\":\"s1\",\"capability\":\"LUT_FILTER\","
                        + "\"execution\":\"DEVICE\",\"params\":{\"preset\":\"COOL\"},\"dependsOn\":[],"
                        + "\"required\":true},{\"stepId\":\"s2\",\"capability\":\"STICKER\",\"execution\":\"DEVICE\","
                        + "\"params\":{\"stickerId\":\"SK-02\"},\"dependsOn\":[\"s1\"],\"required\":true}],"
                        + "\"explain\":\"冷调并加贴纸\"}";
                String body = "{\"choices\":[{\"message\":{\"content\":" + quote(content) + "}}]}";
                send(exchange, 200, "application/json", body.getBytes(StandardCharsets.UTF_8));
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException("无法启动假模型服务", exception);
        }
    }

    private static String quote(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }

    private static void send(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}

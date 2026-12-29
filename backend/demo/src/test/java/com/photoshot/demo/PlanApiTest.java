package com.photoshot.demo;

import com.photoshot.demo.support.ApiTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 文本规划接口集成测试：登录要求、规则降级、追问、禁用能力、云端确认与限流。 */
class PlanApiTest extends ApiTestBase {

    @DynamicPropertySource
    static void disableLlm(DynamicPropertyRegistry registry) {
        registry.add("llm.model", () -> "");
        registry.add("llm.api-key", () -> "");
    }

    @Test
    void plan_requires_login() {
        ApiResponse response = post("/api/ai/plan", null, Map.of("text", "背景虚化"));

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.code()).isEqualTo(20001);
    }

    @Test
    void plan_rule_mode_maps_local_effects() {
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token, Map.of("text", "背景虚化，暖色调，加一个贴纸"));

        assertThat(response.code()).isZero();
        JsonNode data = response.data();
        assertThat(data.path("source").asText()).isEqualTo("RULE");
        assertThat(data.path("needsClarification").asBoolean()).isFalse();
        assertThat(data.path("needsUserConfirm").asBoolean()).isFalse();
        assertThat(capabilities(data.path("steps")))
                .containsExactly("FACE_DETECT", "BLUR", "LUT_FILTER", "STICKER");
        JsonNode steps = data.path("steps");
        assertThat(steps.get(1).path("params").path("radius").asInt()).isEqualTo(40);
        assertThat(steps.get(2).path("params").path("preset").asText()).isEqualTo("WARM");
        assertThat(steps.get(3).path("params").path("stickerId").asText()).isEqualTo("SK-00");
        assertThat(data.path("planNo").asText()).startsWith("pl_");
    }

    @Test
    void plan_rule_mode_maps_id_photo_spec_and_background() {
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token, Map.of("text", "做一张蓝底二寸证件照"));

        assertThat(response.code()).isZero();
        JsonNode data = response.data();
        assertThat(data.path("source").asText()).isEqualTo("RULE");
        assertThat(capabilities(data.path("steps")))
                .containsExactly("FACE_DETECT", "MATTING", "ID_PHOTO_SPEC");
        JsonNode spec = data.path("steps").get(2).path("params");
        assertThat(spec.path("spec").asText()).isEqualTo("2IN");
        assertThat(spec.path("bgColor").asText()).isEqualTo("#438EDB");
    }

    @Test
    void plan_rule_mode_marks_cloud_steps_for_confirmation() {
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token, Map.of("text", "做成动漫风，换成户外背景"));

        assertThat(response.code()).isZero();
        JsonNode data = response.data();
        assertThat(data.path("source").asText()).isEqualTo("RULE");
        assertThat(data.path("needsUserConfirm").asBoolean()).isTrue();
        assertThat(data.path("estimatedCost").asInt()).isEqualTo(2);
        assertThat(capabilities(data.path("steps")))
                .containsExactly("FACE_DETECT", "STYLE_TRANSFER", "GEN_BACKGROUND");
    }

    @Test
    void plan_rule_mode_allows_full_body_bike_edit_via_image_edit() {
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token,
                Map.of("text", "输入照片只有上半身，生成一张我骑自行车的全身照"));

        assertThat(response.code()).isZero();
        JsonNode data = response.data();
        assertThat(data.path("source").asText()).isEqualTo("RULE");
        assertThat(data.path("needsClarification").asBoolean()).isFalse();
        assertThat(data.path("needsUserConfirm").asBoolean()).isTrue();
        assertThat(capabilities(data.path("steps")))
                .containsExactly("FACE_DETECT", "IMAGE_EDIT");
        assertThat(data.path("estimatedCost").asInt()).isEqualTo(1);
    }

    @Test
    void plan_rule_mode_maps_partial_clothing_change_to_image_edit() {
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token,
                Map.of("text", "要骑着自行车的，衣服还是这套，下半身要波点裙"));

        assertThat(response.code()).isZero();
        JsonNode data = response.data();
        assertThat(data.path("needsClarification").asBoolean()).isFalse();
        assertThat(data.path("needsUserConfirm").asBoolean()).isTrue();
        assertThat(capabilities(data.path("steps")))
                .containsExactly("FACE_DETECT", "IMAGE_EDIT");
    }

    @Test
    void plan_rule_mode_maps_clothing_recolor_and_colored_outline_to_image_edit() {
        String token = loginAndGetToken(newPhone());

        ApiResponse response = post("/api/ai/plan", token,
                Map.of("text", "把红衣变成藏蓝色，加白金色描边"));

        assertThat(response.code()).isZero();
        JsonNode data = response.data();
        assertThat(data.path("source").asText()).isEqualTo("RULE");
        assertThat(data.path("needsClarification").asBoolean()).isFalse();
        assertThat(data.path("needsUserConfirm").asBoolean()).isTrue();
        assertThat(capabilities(data.path("steps"))).containsExactly("FACE_DETECT", "IMAGE_EDIT");
        assertThat(data.path("estimatedCost").asInt()).isEqualTo(1);
    }

    @Test
    void plan_rule_mode_rejects_harmful_content() {
        String token = loginAndGetToken(newPhone());

        ApiResponse harmful = post("/api/ai/plan", token, Map.of("text", "做成色情照片"));
        assertThat(harmful.code()).isZero();
        assertThat(harmful.data().path("needsClarification").asBoolean()).isTrue();
        assertThat(harmful.data().path("clarifyQuestion").asText()).contains("无法生成");
        assertThat(harmful.data().path("steps").size()).isZero();
    }

    @Test
    void plan_rule_mode_clarifies_vague_and_rejects_forbidden_requests() {
        String token = loginAndGetToken(newPhone());

        ApiResponse vague = post("/api/ai/plan", token, Map.of("text", "帮我P好看点"));
        assertThat(vague.code()).isZero();
        assertThat(vague.data().path("needsClarification").asBoolean()).isTrue();
        assertThat(vague.data().path("clarifyQuestion").asText()).isNotBlank();
        assertThat(vague.data().path("steps").size()).isZero();

        ApiResponse forbidden = post("/api/ai/plan", token, Map.of("text", "帮我把脸换成别人"));
        assertThat(forbidden.code()).isZero();
        assertThat(forbidden.data().path("needsClarification").asBoolean()).isTrue();
        assertThat(forbidden.data().path("clarifyQuestion").asText()).contains("换脸");
        assertThat(forbidden.data().path("steps").size()).isZero();
    }

    @Test
    void plan_rejects_empty_and_too_long_text() {
        String token = loginAndGetToken(newPhone());

        ApiResponse empty = post("/api/ai/plan", token, Map.of("text", "   "));
        assertThat(empty.code()).isEqualTo(10001);
        assertThat(empty.message()).contains("请输入");

        ApiResponse tooLong = post("/api/ai/plan", token, Map.of("text", "虚化".repeat(101)));
        assertThat(tooLong.code()).isEqualTo(10001);
        assertThat(tooLong.message()).contains("200");
    }

    @Test
    void plan_rate_limits_each_user_after_ten_requests_per_minute() {
        String token = loginAndGetToken(newPhone());

        for (int i = 0; i < 10; i++) {
            ApiResponse allowed = post("/api/ai/plan", token, Map.of("text", "背景虚化"));
            assertThat(allowed.code()).isZero();
        }

        ApiResponse limited = post("/api/ai/plan", token, Map.of("text", "背景虚化"));
        assertThat(limited.code()).isEqualTo(10010);
        assertThat(limited.message()).contains("频繁");
    }

    private List<String> capabilities(JsonNode steps) {
        List<String> list = new ArrayList<>();
        for (JsonNode step : steps) {
            list.add(step.path("capability").asText());
        }
        return list;
    }
}

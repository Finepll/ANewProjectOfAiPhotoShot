package com.photoshot.demo;

import com.photoshot.demo.support.ApiTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 会员规格管理后台集成测试：两档规格 CRUD、上下架、引用保护与角色边界。
 * 所有写操作走真实 HTTP + H2。
 */
class AdminMemberPlanApiTest extends ApiTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void restoreSeedPlan() {
        // Spring 上下文在同配置测试类之间会复用，本用例改过 PL-STD，结束后必须恢复种子数据
        jdbc.update("DELETE FROM app_order WHERE idempotent_key LIKE 'it-plan-ref-%'");
        jdbc.update("MERGE INTO app_member_plan (plan_code, plan_name, plan_type, price, origin_price, " +
                        "duration_days, quota_gain, model_tier, export_max_edge, benefits_json, upgrade_policy, " +
                        "tag, recommend, status, version, effective_at, updated_by, created_at, updated_at) " +
                        "KEY(plan_code) VALUES ('PL-STD', '普通会员', 1, 19.00, 29.00, 30, 20, 'STANDARD', 2400, " +
                        "?, '按剩余天数折算 50%', '基础', 0, 1, 1, CURRENT_TIMESTAMP, 'system', " +
                        "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                "[\"每日 5 张免费额度\",\"高清无水印导出\",\"虚拟影楼基础背景\"]");
    }

    @Test
    void member_plan_two_tier_lifecycle_and_reference_protection() {
        String token = superAdminToken();

        // 删除尚未被引用的普通会员档位，验证物理删除
        assertThat(delete("/api/admin/member/plans/PL-STD?reason=integration-test", token).code()).isZero();

        // 重新创建普通会员档位，规格编号由档位固定生成
        ApiResponse created = post("/api/admin/member/plans", token,
                planBody("", "普通会员", "STANDARD", 1, "21.00", "31.00", 30, 25, true, true));
        assertThat(created.code()).isZero();
        assertThat(created.data().path("planCode").asText()).isEqualTo("PL-STD");
        assertThat(created.data().path("planName").asText()).isEqualTo("普通会员");
        assertThat(created.data().path("modelTier").asText()).isEqualTo("STANDARD");
        assertThat(created.data().path("price").decimalValue()).isEqualByComparingTo("21.00");
        assertThat(created.data().path("status").asBoolean()).isTrue();

        // 同一档位不允许重复创建
        ApiResponse duplicate = post("/api/admin/member/plans", token,
                planBody("", "普通会员", "STANDARD", 1, "21.00", "31.00", 30, 25, true, true));
        assertThat(duplicate.code()).isEqualTo(10001);
        assertThat(duplicate.message()).contains("已存在");

        // 编辑价格、名称、权益
        ApiResponse updated = put("/api/admin/member/plans/PL-STD", token,
                planBody("", "普通会员（测试）", "STANDARD", 1, "23.00", "33.00", 30, 30,
                        false, true));
        assertThat(updated.code()).isZero();
        assertThat(updated.data().path("planName").asText()).isEqualTo("普通会员（测试）");
        assertThat(updated.data().path("price").decimalValue()).isEqualByComparingTo("23.00");
        assertThat(updated.data().path("quotaGain").asInt()).isEqualTo(30);
        assertThat(updated.data().path("version").asInt()).isEqualTo(2);

        // 档位与规格编号创建后不可修改
        ApiResponse changeTier = put("/api/admin/member/plans/PL-STD", token,
                planBody("", "普通会员", "HIGH", 1, "23.00", "33.00", 30, 30, false, true));
        assertThat(changeTier.code()).isEqualTo(10001);
        assertThat(changeTier.message()).contains("档位");

        ApiResponse changeCode = put("/api/admin/member/plans/PL-STD", token,
                planBody("PL-OTHER", "普通会员", "STANDARD", 1, "23.00", "33.00", 30, 30,
                        false, true));
        assertThat(changeCode.code()).isEqualTo(10001);
        assertThat(changeCode.message()).contains("编号");

        // 仅保留按天会员，单次包类型被拒绝
        ApiResponse singlePack = put("/api/admin/member/plans/PL-STD", token,
                planBody("", "普通会员", "STANDARD", 2, "23.00", "33.00", 0, 10, false, true));
        assertThat(singlePack.code()).isEqualTo(10001);
        assertThat(singlePack.message()).contains("单次包");

        // 下架后用户端橱窗不可见，重新上架后恢复
        ApiResponse off = put("/api/admin/member/plans/PL-STD/status", token,
                Map.of("status", 0, "reason", "integration-off"));
        assertThat(off.code()).isZero();
        assertThat(off.data().path("status").asBoolean()).isFalse();
        assertThat(get("/api/pay/plans", null).data().toString()).doesNotContain("PL-STD");

        ApiResponse on = put("/api/admin/member/plans/PL-STD/status", token,
                Map.of("status", 1, "reason", "integration-on"));
        assertThat(on.code()).isZero();
        assertThat(on.data().path("status").asBoolean()).isTrue();
        assertThat(get("/api/pay/plans", null).data().toString()).contains("PL-STD", "PL-HIGH");

        // 产生订单后禁止物理删除，只能下架
        String userToken = loginAndGetToken(newPhone());
        ApiResponse order = post("/api/pay/wechat/jsapi", userToken,
                Map.of("planCode", "PL-STD", "idempotentKey", "it-plan-ref-" + System.nanoTime()));
        assertThat(order.code()).isZero();

        ApiResponse referenced = delete("/api/admin/member/plans/PL-STD?reason=integration-test", token);
        assertThat(referenced.code()).isEqualTo(10001);
        assertThat(referenced.message()).contains("不能删除", "下架");
        assertThat(get("/api/pay/plans", null).data().toString()).contains("PL-STD");

        // 写操作全部留痕
        Set<String> actions = new LinkedHashSet<>();
        for (JsonNode log : get("/api/admin/audit/operation-logs", token).data()) {
            actions.add(log.path("action").asText());
        }
        assertThat(actions).contains("MEMBER_PLAN_DELETE", "MEMBER_PLAN_CREATE",
                "MEMBER_PLAN_UPDATE", "MEMBER_PLAN_OFF", "MEMBER_PLAN_ON");
    }

    @Test
    void auditor_cannot_call_admin_write_operations() {
        String superToken = superAdminToken();
        String auditorToken = createReadOnlyAuditor(superToken);

        assertForbidden(put("/api/admin/users/1/status", auditorToken,
                Map.of("status", 0, "reason", "audit-test")));
        assertForbidden(put("/api/admin/users/1/quota", auditorToken,
                Map.of("delta", 1, "reason", "audit-test")));
        assertForbidden(post("/api/admin/member/orders/NO-SUCH/redeliver", auditorToken,
                Map.of("remark", "audit-test")));
        assertForbidden(post("/api/admin/member/refunds/NO-SUCH/review", auditorToken,
                Map.of("action", "REJECT", "opinion", "audit-test")));
        assertForbidden(put("/api/admin/member/plans/PL-STD/status", auditorToken,
                Map.of("status", 0, "reason", "audit-test")));
    }

    private String createReadOnlyAuditor(String superToken) {
        String username = uniqueUsername("itaud");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("password", "itpass1234");
        body.put("realName", "集成测试审计员");
        body.put("phoneMasked", "138****0099");
        body.put("emailMasked", "it***@photoshot.com");
        body.put("roleCode", "AUDITOR");
        assertThat(post("/api/admin/admins", superToken, body).code()).isZero();

        ApiResponse first = adminLogin(username, "itpass1234");
        assertThat(first.code()).isZero();
        assertThat(first.data().path("mustChangePassword").asBoolean()).isTrue();
        String firstToken = first.data().path("token").asText();

        assertThat(post("/api/admin/auth/change-password", firstToken,
                Map.of("oldPassword", "itpass1234", "newPassword", "newpass1234")).code()).isZero();
        ApiResponse relogin = adminLogin(username, "newpass1234");
        assertThat(relogin.code()).isZero();
        return relogin.data().path("token").asText();
    }

    private void assertForbidden(ApiResponse response) {
        assertThat(response.code()).isEqualTo(20003);
        assertThat(response.message()).contains("权限");
    }

    private Map<String, Object> planBody(String planCode, String planName, String modelTier, int planType,
                                         String price, String originPrice, int durationDays, int quotaGain,
                                         boolean recommend, boolean status) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("planCode", planCode);
        body.put("planName", planName);
        body.put("planType", planType);
        body.put("price", new BigDecimal(price));
        body.put("originPrice", new BigDecimal(originPrice));
        body.put("durationDays", durationDays);
        body.put("quotaGain", quotaGain);
        body.put("modelTier", modelTier);
        body.put("exportMaxEdge", 2400);
        body.put("benefits", List.of("高清无水印导出", "虚拟影楼基础背景"));
        body.put("upgradePolicy", "不支持折算升级");
        body.put("tag", "基础");
        body.put("recommend", recommend);
        body.put("status", status);
        body.put("effectiveAt", "");
        return body;
    }
}

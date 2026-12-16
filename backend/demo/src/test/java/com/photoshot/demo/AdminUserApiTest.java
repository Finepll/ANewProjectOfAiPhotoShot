package com.photoshot.demo;

import com.photoshot.demo.support.ApiTestBase;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.Set;
import java.util.LinkedHashSet;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用户管理后台集成测试：封禁 / 解封实时生效、额度调整与流水、审计留痕。
 */
class AdminUserApiTest extends ApiTestBase {

    @Test
    void ban_and_unban_user_take_effect_immediately() {
        String adminToken = superAdminToken();
        String phone = newPhone();
        ApiResponse login = loginNewUser(phone);
        assertThat(login.code()).isZero();
        String userToken = login.data().path("token").asText();
        long userId = login.data().path("user").path("id").asLong();

        ApiResponse missingReason = put("/api/admin/users/" + userId + "/status", adminToken,
                Map.of("status", 0, "reason", "   "));
        assertThat(missingReason.code()).isEqualTo(10001);
        assertThat(missingReason.message()).contains("原因");

        ApiResponse banned = put("/api/admin/users/" + userId + "/status", adminToken,
                Map.of("status", 0, "reason", "集成测试违规封禁"));
        assertThat(banned.code()).isZero();
        assertThat(banned.data().path("status").asInt()).isZero();
        assertThat(banned.data().path("statusText").asText()).isEqualTo("封禁");
        assertThat(banned.data().path("banReason").asText()).isEqualTo("集成测试违规封禁");

        // 旧令牌立即失效
        ApiResponse blockedMe = get("/api/user/auth/me", userToken);
        assertThat(blockedMe.status()).isEqualTo(401);
        assertThat(blockedMe.code()).isEqualTo(20015);
        assertThat(blockedMe.message()).contains("集成测试违规封禁");

        // 再次登录也会被拦截
        issueCodeDirectly(phone);
        ApiResponse blockedLogin = post("/api/user/auth/login", null, loginBody(phone));
        assertThat(blockedLogin.code()).isEqualTo(20015);
        assertThat(blockedLogin.message()).contains("集成测试违规封禁");

        ApiResponse unbanned = put("/api/admin/users/" + userId + "/status", adminToken,
                Map.of("status", 1, "reason", "复核通过"));
        assertThat(unbanned.code()).isZero();
        assertThat(unbanned.data().path("status").asInt()).isEqualTo(1);
        assertThat(unbanned.data().path("statusText").asText()).isEqualTo("正常");

        ApiResponse me = get("/api/user/auth/me", userToken);
        assertThat(me.code()).isZero();
        assertThat(me.data().path("status").asInt()).isEqualTo(1);

        // 解封后可以重新登录
        issueCodeDirectly(phone);
        assertThat(post("/api/user/auth/login", null, loginBody(phone)).code()).isZero();

        Set<String> actions = operationActions(adminToken);
        assertThat(actions).contains("USER_BAN", "USER_UNBAN");
    }

    @Test
    void quota_adjust_writes_flow_and_rejects_invalid_changes() {
        String adminToken = superAdminToken();
        ApiResponse login = loginNewUser(newPhone());
        String userToken = login.data().path("token").asText();
        long userId = login.data().path("user").path("id").asLong();
        assertThat(login.data().path("quota").path("balance").asInt()).isEqualTo(5);

        ApiResponse granted = put("/api/admin/users/" + userId + "/quota", adminToken,
                Map.of("delta", 7, "reason", "集成测试活动补发"));
        assertThat(granted.code()).isZero();
        assertThat(granted.data().path("delta").asInt()).isEqualTo(7);
        assertThat(granted.data().path("balance").asInt()).isEqualTo(12);
        String flowNo = granted.data().path("flowNo").asText();
        assertThat(flowNo).startsWith("ADJ");

        ApiResponse me = get("/api/user/auth/me", userToken);
        assertThat(me.code()).isZero();
        assertThat(me.data().path("quotaBalance").asInt()).isEqualTo(12);

        JsonNode flows = get("/api/user/auth/quota/flows", userToken).data();
        JsonNode adjustedFlow = null;
        for (JsonNode flow : flows) {
            if (flowNo.equals(flow.path("bizNo").asText())) {
                adjustedFlow = flow;
            }
        }
        assertThat(adjustedFlow).isNotNull();
        assertThat(adjustedFlow.path("changeType").asInt()).isEqualTo(4);
        assertThat(adjustedFlow.path("delta").asInt()).isEqualTo(7);
        assertThat(adjustedFlow.path("balanceAfter").asInt()).isEqualTo(12);
        assertThat(adjustedFlow.path("remark").asText()).isEqualTo("集成测试活动补发");

        ApiResponse deducted = put("/api/admin/users/" + userId + "/quota", adminToken,
                Map.of("delta", -4, "reason", "集成测试扣减"));
        assertThat(deducted.code()).isZero();
        assertThat(deducted.data().path("balance").asInt()).isEqualTo(8);

        ApiResponse zero = put("/api/admin/users/" + userId + "/quota", adminToken,
                Map.of("delta", 0, "reason", "集成测试零变更"));
        assertThat(zero.code()).isEqualTo(10001);
        assertThat(zero.message()).contains("不能为 0");

        ApiResponse overdraw = put("/api/admin/users/" + userId + "/quota", adminToken,
                Map.of("delta", -999, "reason", "集成测试余额不足"));
        assertThat(overdraw.code()).isEqualTo(40001);
        assertThat(get("/api/user/auth/me", userToken).data().path("quotaBalance").asInt()).isEqualTo(8);

        ApiResponse blankReason = put("/api/admin/users/" + userId + "/quota", adminToken,
                Map.of("delta", 1, "reason", " "));
        assertThat(blankReason.code()).isEqualTo(10001);

        ApiResponse missingUser = put("/api/admin/users/999999/quota", adminToken,
                Map.of("delta", 1, "reason", "集成测试不存在用户"));
        assertThat(missingUser.code()).isEqualTo(10001);
        assertThat(missingUser.message()).contains("用户不存在");

        assertThat(operationActions(adminToken)).contains("QUOTA_ADJUST");
    }

    private Set<String> operationActions(String adminToken) {
        Set<String> actions = new LinkedHashSet<>();
        for (JsonNode log : get("/api/admin/audit/operation-logs", adminToken).data()) {
            actions.add(log.path("action").asText());
        }
        return actions;
    }
}

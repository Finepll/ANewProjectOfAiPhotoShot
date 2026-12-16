package com.photoshot.demo;

import com.photoshot.demo.support.ApiTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 订单人工补发与退款审批集成测试。
 * 通过真实下单 / 支付接口构造订单，再模拟“已支付未入账”和“待审批退款单”场景。
 */
class AdminOrderRefundApiTest extends ApiTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void redeliver_only_fills_missing_benefits_once() {
        String adminToken = superAdminToken();
        EmailSession session = loginWithEmail();
        String orderNo = createOrder(session.token(), "PL-STD");

        // 尚未支付的订单不允许补发
        ApiResponse unpaid = post("/api/admin/member/orders/" + orderNo + "/redeliver", adminToken,
                Map.of("remark", "未支付订单不应补发"));
        assertThat(unpaid.code()).isEqualTo(40011);
        assertThat(unpaid.message()).contains("已支付");

        // 模拟已支付但结算未入账：只改订单状态，不写额度 / 会员
        LocalDateTime now = LocalDateTime.now();
        int changed = jdbc.update("UPDATE app_order SET status = 2, channel_trade_no = ?, paid_at = ?, "
                        + "updated_at = ? WHERE order_no = ? AND status = 1",
                "MOCKUNSETTLED" + System.nanoTime(), now, now, orderNo);
        assertThat(changed).isEqualTo(1);

        ApiResponse beforeMember = get("/api/pay/member", session.token());
        assertThat(beforeMember.code()).isZero();
        assertThat(beforeMember.data().path("active").asBoolean()).isFalse();
        assertThat(beforeMember.data().path("quotaBalance").asInt()).isEqualTo(5);

        ApiResponse redelivered = post("/api/admin/member/orders/" + orderNo + "/redeliver", adminToken,
                Map.of("remark", "支付回调丢失人工补发"));
        assertThat(redelivered.code()).isZero();
        assertThat(redelivered.data().path("quotaAdded").asInt()).isEqualTo(20);
        assertThat(redelivered.data().path("memberDaysAdded").asInt()).isEqualTo(30);
        assertThat(redelivered.data().path("balance").asInt()).isEqualTo(25);

        ApiResponse member = get("/api/pay/member", session.token());
        assertThat(member.code()).isZero();
        assertThat(member.data().path("active").asBoolean()).isTrue();
        assertThat(member.data().path("planCode").asText()).isEqualTo("PL-STD");
        assertThat(member.data().path("quotaBalance").asInt()).isEqualTo(25);

        // 正常已入账后重复补发必须拒绝，不能重复赠额
        ApiResponse duplicate = post("/api/admin/member/orders/" + orderNo + "/redeliver", adminToken,
                Map.of("remark", "重复补发测试"));
        assertThat(duplicate.code()).isEqualTo(40011);
        assertThat(duplicate.message()).contains("无需补发");

        long payFlows = 0;
        for (JsonNode flow : get("/api/user/auth/quota/flows", session.token()).data()) {
            if (("PAY_" + orderNo).equals(flow.path("bizNo").asText())) {
                payFlows++;
            }
        }
        assertThat(payFlows).isEqualTo(1);
        assertThat(operationActions(adminToken)).contains("ORDER_REDELIVER");
    }

    @Test
    void refund_over_used_benefit_requires_second_review_then_recycles() {
        String adminToken = superAdminToken();
        EmailSession session = loginWithEmail();
        String orderNo = createOrder(session.token(), "PL-STD");
        assertThat(payOrder(session.token(), orderNo).code()).isZero();
        String refundNo = insertPendingRefund(orderNo, session.userId(), new BigDecimal("19.00"), 1);

        ApiResponse blankOpinion = post("/api/admin/member/refunds/" + refundNo + "/review", adminToken,
                Map.of("action", "APPROVE", "opinion", " ", "recycle", true));
        assertThat(blankOpinion.code()).isEqualTo(10001);

        // 初审：权益已使用，必须转主管复核，不立即退款
        ApiResponse first = post("/api/admin/member/refunds/" + refundNo + "/review", adminToken,
                Map.of("action", "APPROVE", "opinion", "初审通过转复核", "recycle", true));
        assertThat(first.code()).isZero();
        assertThat(first.data().path("status").asInt()).isEqualTo(2);
        assertThat(first.data().path("statusText").asText()).isEqualTo("待复核");
        assertThat(first.data().path("quotaRecycled").asInt()).isZero();
        assertThat(get("/api/pay/orders/" + orderNo, session.token()).data().path("status").asInt()).isEqualTo(2);

        // 终审：订单转已退款，回收未消费额度与会员时长
        ApiResponse second = post("/api/admin/member/refunds/" + refundNo + "/review", adminToken,
                Map.of("action", "APPROVE", "opinion", "终审通过", "recycle", true));
        assertThat(second.code()).isZero();
        assertThat(second.data().path("status").asInt()).isEqualTo(4);
        assertThat(second.data().path("quotaRecycled").asInt()).isEqualTo(20);

        ApiResponse order = get("/api/pay/orders/" + orderNo, session.token());
        assertThat(order.code()).isZero();
        assertThat(order.data().path("status").asInt()).isEqualTo(5);
        assertThat(order.data().path("quotaBalance").asInt()).isEqualTo(5);
        assertThat(order.data().path("memberActive").asBoolean()).isFalse();

        Map<String, Object> stored = jdbc.queryForMap(
                "SELECT status, quota_recycled, channel_refund_no FROM app_refund WHERE refund_no = ?", refundNo);
        assertThat(((Number) stored.get("status")).intValue()).isEqualTo(4);
        assertThat(((Number) stored.get("quota_recycled")).intValue()).isEqualTo(20);
        assertThat(String.valueOf(stored.get("channel_refund_no"))).startsWith("MOCKADM");

        // 已结束的退款单不可重复审批
        ApiResponse repeat = post("/api/admin/member/refunds/" + refundNo + "/review", adminToken,
                Map.of("action", "APPROVE", "opinion", "重复审批", "recycle", true));
        assertThat(repeat.code()).isEqualTo(10001);
        assertThat(operationActions(adminToken)).contains("REFUND_REVIEW", "REFUND_APPROVE");
    }

    @Test
    void refund_reject_persists_reason_and_keeps_order_active() {
        String adminToken = superAdminToken();
        EmailSession session = loginWithEmail();
        String orderNo = createOrder(session.token(), "PL-STD");
        assertThat(payOrder(session.token(), orderNo).code()).isZero();
        String refundNo = insertPendingRefund(orderNo, session.userId(), new BigDecimal("19.00"), 0);

        ApiResponse rejected = post("/api/admin/member/refunds/" + refundNo + "/review", adminToken,
                Map.of("action", "REJECT", "opinion", "凭证不足", "recycle", false));
        assertThat(rejected.code()).isZero();
        assertThat(rejected.data().path("status").asInt()).isEqualTo(3);
        assertThat(rejected.data().path("statusText").asText()).isEqualTo("已驳回");

        ApiResponse order = get("/api/pay/orders/" + orderNo, session.token());
        assertThat(order.data().path("status").asInt()).isEqualTo(2);
        assertThat(order.data().path("quotaBalance").asInt()).isEqualTo(25);
        assertThat(order.data().path("memberActive").asBoolean()).isTrue();

        Map<String, Object> stored = jdbc.queryForMap(
                "SELECT status, reject_reason FROM app_refund WHERE refund_no = ?", refundNo);
        assertThat(((Number) stored.get("status")).intValue()).isEqualTo(3);
        assertThat(String.valueOf(stored.get("reject_reason"))).isEqualTo("凭证不足");

        ApiResponse repeat = post("/api/admin/member/refunds/" + refundNo + "/review", adminToken,
                Map.of("action", "REJECT", "opinion", "重复驳回"));
        assertThat(repeat.code()).isEqualTo(10001);
        assertThat(operationActions(adminToken)).contains("REFUND_REJECT");
    }

    @Test
    void refund_approve_without_recycle_keeps_benefits() {
        String adminToken = superAdminToken();
        EmailSession session = loginWithEmail();
        String orderNo = createOrder(session.token(), "PL-STD");
        assertThat(payOrder(session.token(), orderNo).code()).isZero();
        String refundNo = insertPendingRefund(orderNo, session.userId(), new BigDecimal("19.00"), 0);

        // 19 元且未使用权益：初审可直接终审；选择不回收权益
        ApiResponse approved = post("/api/admin/member/refunds/" + refundNo + "/review", adminToken,
                Map.of("action", "APPROVE", "opinion", "特殊补偿不回收", "recycle", false));
        assertThat(approved.code()).isZero();
        assertThat(approved.data().path("status").asInt()).isEqualTo(4);
        assertThat(approved.data().path("quotaRecycled").asInt()).isZero();

        ApiResponse order = get("/api/pay/orders/" + orderNo, session.token());
        assertThat(order.data().path("status").asInt()).isEqualTo(5);
        assertThat(order.data().path("quotaBalance").asInt()).isEqualTo(25);
        assertThat(order.data().path("memberActive").asBoolean()).isTrue();
    }

    /* ---------------- 测试辅助 ---------------- */

    private record EmailSession(String token, long userId) {
    }

    private EmailSession loginWithEmail() {
        String email = "adm" + System.nanoTime() + "@example.com";
        ApiResponse send = post("/api/user/auth/email/code", null, Map.of("email", email));
        assertThat(send.code()).isZero();
        ApiResponse login = post("/api/user/auth/email/login", null, Map.of(
                "email", email,
                "code", TEST_SMS_CODE,
                "deviceId", "it-device-admin-write",
                "registerSource", "H5",
                "agreements", allAgreements()));
        assertThat(login.code()).isZero();
        return new EmailSession(login.data().path("token").asText(),
                login.data().path("user").path("id").asLong());
    }

    private String createOrder(String userToken, String planCode) {
        ApiResponse created = post("/api/pay/wechat/jsapi", userToken,
                Map.of("planCode", planCode, "idempotentKey", "it-admin-write-" + System.nanoTime()));
        assertThat(created.code()).isZero();
        return created.data().path("orderNo").asText();
    }

    private ApiResponse payOrder(String userToken, String orderNo) {
        return post("/api/pay/wechat/mock-success", userToken, Map.of("orderNo", orderNo));
    }

    private String insertPendingRefund(String orderNo, long userId, BigDecimal amount, int usedBenefit) {
        String refundNo = "RFIT" + System.nanoTime();
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("INSERT INTO app_refund (refund_no, order_no, user_id, amount, reason_code, reason_text, "
                        + "status, used_benefit, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?, ?)",
                refundNo, orderNo, userId, amount, "误操作下单", "集成测试退款申请", usedBenefit, now, now);
        return refundNo;
    }

    private Set<String> operationActions(String adminToken) {
        Set<String> actions = new LinkedHashSet<>();
        for (JsonNode log : get("/api/admin/audit/operation-logs", adminToken).data()) {
            actions.add(log.path("action").asText());
        }
        return actions;
    }
}

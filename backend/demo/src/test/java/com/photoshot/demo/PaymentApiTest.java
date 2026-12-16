package com.photoshot.demo;

import com.photoshot.demo.support.ApiTestBase;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 会员支付闭环集成测试：真实 HTTP + H2 表。
 *
 * 重点验证：订单落库、mock 结算、会员延期、额度入账、查单/列表/会员状态
 * 都以服务端为准，重复调用 mock-success 不重复发放。
 */
class PaymentApiTest extends ApiTestBase {

    private String loginAndGetToken() {
        String email = "pay" + System.nanoTime() + "@example.com";
        ApiResponse send = post("/api/user/auth/email/code", null, Map.of("email", email));
        assertThat(send.code()).isZero();

        ApiResponse login = post("/api/user/auth/email/login", null, Map.of(
                "email", email,
                "code", TEST_SMS_CODE,
                "deviceId", "it-device-pay",
                "registerSource", "H5",
                "agreements", allAgreements()));
        assertThat(login.code()).isZero();
        return login.data().path("token").asText();
    }

    @Test
    void mock_payment_settles_order_member_and_quota_once() {
        String token = loginAndGetToken();

        ApiResponse plans = get("/api/pay/plans", null);
        assertThat(plans.code()).isZero();
        assertThat(plans.data().isArray()).isTrue();
        assertThat(plans.data().size()).isEqualTo(2);
        assertThat(plans.data().toString()).contains("PL-STD", "PL-HIGH", "普通会员", "超级会员");

        String idempotentKey = "it-pay-" + System.nanoTime();
        ApiResponse create = post("/api/pay/wechat/jsapi", token,
                Map.of("planCode", "PL-STD", "idempotentKey", idempotentKey));
        assertThat(create.code()).isZero();
        assertThat(create.data().path("mock").asBoolean()).isTrue();
        assertThat(create.data().path("status").asInt()).isEqualTo(1);
        assertThat(create.data().path("statusText").asText()).isEqualTo("支付中");
        assertThat(create.data().path("amount").decimalValue()).isEqualByComparingTo("19.00");
        assertThat(create.data().hasNonNull("payment")).isFalse();
        String orderNo = create.data().path("orderNo").asText();
        assertThat(orderNo).startsWith("AP");

        // 同一个幂等键重复下单只返回同一订单，不新建订单
        ApiResponse repeatCreate = post("/api/pay/wechat/jsapi", token,
                Map.of("planCode", "PL-STD", "idempotentKey", idempotentKey));
        assertThat(repeatCreate.code()).isZero();
        assertThat(repeatCreate.data().path("orderNo").asText()).isEqualTo(orderNo);

        ApiResponse paid = post("/api/pay/wechat/mock-success", token, Map.of("orderNo", orderNo));
        assertThat(paid.code()).isZero();
        assertThat(paid.data().path("status").asInt()).isEqualTo(2);
        assertThat(paid.data().path("statusText").asText()).isEqualTo("已支付");
        assertThat(paid.data().path("quotaGain").asInt()).isEqualTo(20);
        assertThat(paid.data().path("quotaBalance").asInt()).isEqualTo(25);
        assertThat(paid.data().path("memberActive").asBoolean()).isTrue();
        assertThat(paid.data().path("memberPlanName").asText()).isEqualTo("普通会员");
        assertThat(paid.data().path("memberExpireAt").isTextual()).isTrue();
        assertThat(paid.data().path("transactionId").asText()).startsWith("MOCK");

        // 重复结算必须幂等：额度不再增加
        ApiResponse paidAgain = post("/api/pay/wechat/mock-success", token, Map.of("orderNo", orderNo));
        assertThat(paidAgain.code()).isZero();
        assertThat(paidAgain.data().path("quotaBalance").asInt()).isEqualTo(25);

        ApiResponse orders = get("/api/pay/orders?limit=20", token);
        assertThat(orders.code()).isZero();
        assertThat(orders.data().isArray()).isTrue();
        assertThat(orders.data().size()).isGreaterThanOrEqualTo(1);
        assertThat(orders.data().toString()).contains(orderNo);

        ApiResponse member = get("/api/pay/member", token);
        assertThat(member.code()).isZero();
        assertThat(member.data().path("active").asBoolean()).isTrue();
        assertThat(member.data().path("planCode").asText()).isEqualTo("PL-STD");
        assertThat(member.data().path("quotaBalance").asInt()).isEqualTo(25);
        assertThat(member.data().path("benefits").isArray()).isTrue();
        assertThat(member.data().path("benefits").toString()).contains("高清无水印导出");

        ApiResponse me = get("/api/user/auth/me", token);
        assertThat(me.code()).isZero();
        assertThat(me.data().path("quotaBalance").asInt()).isEqualTo(25);

        // mock 退款：订单转已退款，会员失效，只回收本单仍未被消费的 20 次额度（保留注册赠送 5 次）
        ApiResponse refund = post("/api/pay/orders/" + orderNo + "/mock-refund", token,
                Map.of("reasonCode", "误操作下单", "reasonText", "集成测试"));
        assertThat(refund.code()).isZero();
        assertThat(refund.data().path("status").asInt()).isEqualTo(5);
        assertThat(refund.data().path("statusText").asText()).isEqualTo("已退款");
        assertThat(refund.data().path("quotaBalance").asInt()).isEqualTo(5);
        assertThat(refund.data().path("memberActive").asBoolean()).isFalse();

        // 重复退款与退款后再次 mock-success 都不得恢复权益
        ApiResponse refundAgain = post("/api/pay/orders/" + orderNo + "/mock-refund", token,
                Map.of("reasonCode", "重复点击"));
        assertThat(refundAgain.code()).isZero();
        assertThat(refundAgain.data().path("quotaBalance").asInt()).isEqualTo(5);

        ApiResponse payAfterRefund = post("/api/pay/wechat/mock-success", token, Map.of("orderNo", orderNo));
        assertThat(payAfterRefund.code()).isZero();
        assertThat(payAfterRefund.data().path("status").asInt()).isEqualTo(5);
        assertThat(payAfterRefund.data().path("quotaBalance").asInt()).isEqualTo(5);

        ApiResponse memberAfterRefund = get("/api/pay/member", token);
        assertThat(memberAfterRefund.code()).isZero();
        assertThat(memberAfterRefund.data().path("active").asBoolean()).isFalse();
        assertThat(memberAfterRefund.data().path("quotaBalance").asInt()).isEqualTo(5);
    }
}

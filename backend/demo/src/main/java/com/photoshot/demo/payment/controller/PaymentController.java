package com.photoshot.demo.payment.controller;

import com.photoshot.demo.common.ApiResult;
import com.photoshot.demo.payment.dto.CreatePaymentRequest;
import com.photoshot.demo.payment.dto.MemberPlanView;
import com.photoshot.demo.payment.dto.MemberStatusView;
import com.photoshot.demo.payment.dto.MockRefundRequest;
import com.photoshot.demo.payment.dto.PaymentOrderView;
import com.photoshot.demo.payment.dto.WxOpenidRequest;
import com.photoshot.demo.payment.service.PaymentRefundService;
import com.photoshot.demo.payment.service.PaymentService;
import com.photoshot.demo.security.AuthContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** C 端会员支付接口（F-PAY-02）。所有接口都需要用户端 JWT。 */
@RestController
@RequestMapping("/api/pay")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;
    private final PaymentRefundService paymentRefundService;

    /** 会员规格橱窗：价格、权益与赠送额度由服务端数据库下发。 */
    @GetMapping("/plans")
    public ApiResult<List<MemberPlanView>> plans() {
        return ApiResult.ok(paymentService.plans());
    }

    /** 当前用户的会员状态与剩余额度。 */
    @GetMapping("/member")
    public ApiResult<MemberStatusView> member() {
        return ApiResult.ok(paymentService.memberStatus(AuthContext.requireUserId()));
    }

    /** wx.login 的 code 换 openid 并绑定当前用户。 */
    @PostMapping("/wechat/openid")
    public ApiResult<Map<String, Object>> bindOpenid(@Valid @RequestBody WxOpenidRequest request) {
        long userId = AuthContext.requireUserId();
        paymentService.bindOpenid(userId, request.code());
        return ApiResult.ok(Map.of("bound", true));
    }

    /** 创建 JSAPI 预支付单；金额以服务端会员规格为准。 */
    @PostMapping("/wechat/jsapi")
    public ApiResult<PaymentOrderView> create(@Valid @RequestBody CreatePaymentRequest request) {
        return ApiResult.ok(paymentService.create(AuthContext.requireUserId(), request));
    }

    /** 本地开发专用：mock 模式下把订单置为已支付并入账。 */
    @PostMapping("/wechat/mock-success")
    public ApiResult<PaymentOrderView> mockSuccess(@RequestBody Map<String, String> body) {
        String orderNo = body == null ? null : body.get("orderNo");
        return ApiResult.ok(paymentService.mockSuccess(AuthContext.requireUserId(), orderNo));
    }

    /** 查询单个订单；未收到回调时可作为补偿查单。 */
    @GetMapping("/orders/{orderNo}")
    public ApiResult<PaymentOrderView> query(@PathVariable String orderNo) {
        return ApiResult.ok(paymentService.query(AuthContext.requireUserId(), orderNo));
    }

    /** 我的订单列表。 */
    @GetMapping("/orders")
    public ApiResult<List<PaymentOrderView>> list(@RequestParam(defaultValue = "20") int limit) {
        return ApiResult.ok(paymentService.list(AuthContext.requireUserId(), limit));
    }

    /** 关闭未支付订单。 */
    @PostMapping("/orders/{orderNo}/close")
    public ApiResult<PaymentOrderView> close(@PathVariable String orderNo) {
        return ApiResult.ok(paymentService.close(AuthContext.requireUserId(), orderNo));
    }

    /** 本地开发专用：mock 模式下立即退款并回收会员时长与未消费额度。 */
    @PostMapping("/orders/{orderNo}/mock-refund")
    public ApiResult<PaymentOrderView> mockRefund(@PathVariable String orderNo,
                                                  @Valid @RequestBody(required = false) MockRefundRequest request) {
        long userId = AuthContext.requireUserId();
        paymentRefundService.refundMock(userId, orderNo,
                request == null ? null : request.reasonCode(),
                request == null ? null : request.reasonText());
        return ApiResult.ok(paymentService.query(userId, orderNo));
    }
}

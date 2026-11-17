package com.photoshot.demo.payment.controller;

import com.photoshot.demo.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 微信支付结果回调。该路径在 WebConfig 中排除登录态拦截器。
 * 成功必须返回 200 + {"code":"SUCCESS"}，否则微信会按策略重试。
 */
@Slf4j
@RestController
@RequestMapping("/api/pay/wechat")
@RequiredArgsConstructor
public class WxPayNotifyController {

    private final PaymentService paymentService;

    @PostMapping("/notify")
    public ResponseEntity<Map<String, String>> notify(
            @RequestHeader(value = "Wechatpay-Serial", required = false) String serial,
            @RequestHeader(value = "Wechatpay-Nonce", required = false) String nonce,
            @RequestHeader(value = "Wechatpay-Signature", required = false) String signature,
            @RequestHeader(value = "Wechatpay-Timestamp", required = false) String timestamp,
            @RequestBody String body) {
        try {
            paymentService.handleNotify(serial, nonce, signature, timestamp, body);
            return ResponseEntity.ok(Map.of("code", "SUCCESS", "message", "成功"));
        } catch (Exception e) {
            log.warn("微信支付回调处理失败：{}", e.getMessage());
            return ResponseEntity.status(500).body(Map.of("code", "FAIL", "message", "失败"));
        }
    }
}

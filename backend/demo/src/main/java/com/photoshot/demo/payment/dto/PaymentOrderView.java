package com.photoshot.demo.payment.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 支付订单视图。小程序只依赖这里，不直接接触数据库字段。
 *
 * @param payment 真实支付时给 wx.requestPayment 的参数；mock 模式为 null
 */
public record PaymentOrderView(
        String orderNo,
        String planCode,
        String planName,
        BigDecimal amount,
        int status,
        String statusText,
        String channel,
        String transactionId,
        LocalDateTime createdAt,
        LocalDateTime paidAt,
        int quotaGain,
        int quotaBalance,
        boolean memberActive,
        String memberPlanName,
        LocalDateTime memberExpireAt,
        boolean mock,
        Map<String, String> payment
) {
}

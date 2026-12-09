package com.photoshot.demo.payment.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 支付订单（app_order）。状态：0待支付 1支付中 2已支付 3已关闭 4退款中 5已退款。 */
@Data
public class PaymentOrder {

    private Long id;
    private String orderNo;
    private Long userId;
    private String planCode;
    private String planSnapshot;
    private BigDecimal amount;
    private BigDecimal discountAmount;
    private Integer status;
    private String channel;
    private String channelTradeNo;
    private String prepayId;
    private String idempotentKey;
    private LocalDateTime paidAt;
    private LocalDateTime closedAt;
    private LocalDateTime expireAt;
    private Integer refundStatus;
    private Integer quotaGain;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public boolean isPaid() {
        return status != null && status == 2;
    }

    public boolean isPending() {
        return status != null && (status == 0 || status == 1);
    }
}

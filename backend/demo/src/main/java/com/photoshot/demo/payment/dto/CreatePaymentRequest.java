package com.photoshot.demo.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建微信支付订单。
 *
 * @param planCode      会员规格码，金额以数据库 app_member_plan.price 为准
 * @param idempotentKey 客户端幂等键；同一键重复请求只返回同一订单
 * @param code          wx.login 拿到的临时 code；已绑定 openid 时可不传
 */
public record CreatePaymentRequest(
        @NotBlank(message = "请选择会员规格")
        String planCode,
        @Size(max = 64, message = "幂等键过长")
        String idempotentKey,
        String code
) {
}

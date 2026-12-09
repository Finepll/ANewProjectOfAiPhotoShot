package com.photoshot.demo.payment.dto;

import jakarta.validation.constraints.NotBlank;

/** 用 wx.login 的 code 绑定 openid。 */
public record WxOpenidRequest(
        @NotBlank(message = "缺少微信登录 code")
        String code
) {
}

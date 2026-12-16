package com.photoshot.demo.payment.dto;

import jakarta.validation.constraints.Size;

/** mock 退款请求：只影响课程验收环境，不发起真实资金退款。 */
public record MockRefundRequest(
        @Size(max = 32, message = "退款原因编码过长")
        String reasonCode,

        @Size(max = 300, message = "退款说明过长")
        String reasonText
) {
}

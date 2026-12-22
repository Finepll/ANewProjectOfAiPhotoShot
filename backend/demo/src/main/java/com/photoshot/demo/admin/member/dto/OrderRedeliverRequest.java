package com.photoshot.demo.admin.member.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 订单人工补发（F-ADM-06） */
public record OrderRedeliverRequest(
        @NotBlank(message = "人工补发必须填写备注")
        @Size(max = 200, message = "补发备注最长 200 字")
        String remark
) {
}

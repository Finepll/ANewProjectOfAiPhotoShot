package com.photoshot.demo.admin.member.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** 会员规格上下架（F-ADM-05） */
public record MemberPlanStatusRequest(
        @Min(value = 0, message = "状态值不合法")
        @Max(value = 1, message = "状态值不合法")
        int status,
        String reason
) {
}

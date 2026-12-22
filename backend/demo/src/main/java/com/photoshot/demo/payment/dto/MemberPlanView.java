package com.photoshot.demo.payment.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 会员规格视图（F-PAY-01）。价格、权益、赠送额度全部来自 app_member_plan，客户端不内置。
 */
public record MemberPlanView(
        String planCode,
        String planName,
        int planType,
        BigDecimal price,
        BigDecimal originPrice,
        int durationDays,
        String durationText,
        int quotaGain,
        String modelTier,
        int exportMaxEdge,
        List<String> benefits,
        String tag,
        boolean recommend
) {
}

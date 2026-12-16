package com.photoshot.demo.payment.dto;

import java.time.LocalDateTime;
import java.util.List;

/** 当前用户的会员状态；无有效会员时 active=false，额度仍然返回。 */
public record MemberStatusView(
        boolean active,
        String planCode,
        String planName,
        LocalDateTime effectiveAt,
        LocalDateTime expireAt,
        String orderNo,
        int daysLeft,
        int quotaBalance,
        List<String> benefits,
        boolean mock
) {
}

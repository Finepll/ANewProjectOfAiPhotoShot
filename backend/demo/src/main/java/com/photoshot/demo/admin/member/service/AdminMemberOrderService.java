package com.photoshot.demo.admin.member.service;

import com.photoshot.demo.admin.service.AdminAuthService;
import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.payment.dao.PaymentOrderDao;
import com.photoshot.demo.payment.dao.UserMemberDao;
import com.photoshot.demo.payment.entity.PaymentOrder;
import com.photoshot.demo.payment.entity.UserMember;
import com.photoshot.demo.security.LoginUser;
import com.photoshot.demo.user.service.QuotaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 订单人工补发（F-ADM-06）。
 *
 * 补发只补「缺失权益」：额度流水与会员记录分别判断，已存在的不重复发放。
 * 已支付但未成功入账的订单才会产生实际补发，正常已入账订单会被拒绝。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminMemberOrderService {

    private final PaymentOrderDao orderDao;
    private final UserMemberDao memberDao;
    private final QuotaService quotaService;
    private final AdminAuthService adminAuthService;
    private final ObjectMapper objectMapper;

    @Transactional
    public Map<String, Object> redeliver(String orderNo, String remark, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        PaymentOrder order = orderDao.findByOrderNo(orderNo)
                .orElseThrow(() -> BizException.of(ErrorCodes.ORDER_NOT_FOUND, "订单不存在"));
        if (order.getStatus() == null || order.getStatus() != 2) {
            throw BizException.of(ErrorCodes.ORDER_STATUS_INVALID, "仅已支付订单可以人工补发");
        }
        if (remark == null || remark.trim().isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "人工补发必须填写备注");
        }

        JsonNode snapshot = readSnapshot(order.getPlanSnapshot());
        int planType = snapshot.path("planType").asInt(1);
        int durationDays = snapshot.path("durationDays").asInt(0);
        int quotaGain = order.getQuotaGain() == null ? 0 : order.getQuotaGain();

        boolean quotaDelivered = quotaGain <= 0 || quotaService.hasFlow("PAY_" + orderNo);
        boolean membershipDelivered = planType != 1 || durationDays <= 0
                || memberDao.existsByOrderNo(orderNo);

        if (quotaDelivered && membershipDelivered) {
            throw BizException.of(ErrorCodes.ORDER_STATUS_INVALID,
                    "该订单权益已发放，无需补发；如需额外补偿请使用额度调整并填写原因");
        }

        int balanceBefore = quotaService.balanceOf(order.getUserId());
        int quotaAdded = 0;
        if (!quotaDelivered) {
            quotaService.change(order.getUserId(), quotaGain, QuotaService.TYPE_MEMBER_GRANT,
                    "PAY_" + orderNo, null, orderNo, operator.name(),
                    "人工补发：" + remark.trim(), null);
            quotaAdded = quotaGain;
        }

        int memberDaysAdded = 0;
        if (!membershipDelivered) {
            LocalDateTime now = LocalDateTime.now();
            UserMember active = memberDao.findActive(order.getUserId(), now).orElse(null);
            LocalDateTime base = active != null && active.getExpireAt() != null
                    && active.getExpireAt().isAfter(now) ? active.getExpireAt() : now;
            LocalDateTime expireAt = base.plusDays(durationDays);
            if (active == null) {
                memberDao.insert(order.getUserId(), order.getPlanCode(), order.getPlanSnapshot(), now, expireAt,
                        orderNo, now);
            } else {
                memberDao.extend(active.getId(), order.getPlanCode(), order.getPlanSnapshot(), expireAt,
                        orderNo, now);
            }
            memberDaysAdded = durationDays;
        }

        int balanceAfter = quotaService.balanceOf(order.getUserId());
        Map<String, Object> before = map("orderNo", orderNo, "status", order.getStatus(),
                "quotaBalance", balanceBefore, "quotaDelivered", quotaDelivered,
                "membershipDelivered", membershipDelivered);
        Map<String, Object> after = map("orderNo", orderNo, "quotaAdded", quotaAdded,
                "memberDaysAdded", memberDaysAdded, "quotaBalance", balanceAfter,
                "remark", remark.trim(), "operator", operator.name());
        adminAuthService.audit("ORDER", "ORDER_REDELIVER", orderNo,
                toJson(before), toJson(after), clientIp);
        log.info("订单人工补发 orderNo={} quotaAdded={} memberDaysAdded={} operator={}",
                orderNo, quotaAdded, memberDaysAdded, operator.name());
        return map(
                "orderNo", orderNo,
                "quotaAdded", quotaAdded,
                "memberDaysAdded", memberDaysAdded,
                "balance", balanceAfter,
                "message", "补发完成"
        );
    }

    private JsonNode readSnapshot(String snapshot) {
        if (snapshot == null || snapshot.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(snapshot);
        } catch (Exception exception) {
            log.warn("订单规格快照解析失败：{}", exception.getMessage());
            return objectMapper.createObjectNode();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("JSON 序列化失败", exception);
        }
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return map;
    }
}

package com.photoshot.demo.payment.service;

import com.photoshot.demo.payment.dao.PaymentOrderDao;
import com.photoshot.demo.payment.dao.UserMemberDao;
import com.photoshot.demo.payment.entity.PaymentOrder;
import com.photoshot.demo.payment.entity.UserMember;
import com.photoshot.demo.user.service.QuotaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;

/**
 * 支付成功后的入账：订单状态、会员有效期、云增强次数必须在同一个事务里完成。
 * 订单状态用条件更新保证幂等；额度流水再用业务号兜底。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentSettlementService {

    private final PaymentOrderDao orderDao;
    private final UserMemberDao memberDao;
    private final QuotaService quotaService;
    private final ObjectMapper objectMapper;

    /**
     * @return true=本次真正入账；false=订单已处理过（重复回调）
     */
    @Transactional
    public boolean settle(String orderNo, String transactionId, LocalDateTime paidAt) {
        PaymentOrder order = orderDao.findByOrderNo(orderNo)
                .orElseThrow(() -> new IllegalStateException("订单不存在：" + orderNo));
        if (order.isPaid()) {
            return false;
        }

        int changed = orderDao.markPaid(orderNo, transactionId, paidAt);
        if (changed == 0) {
            // 另一个回调/查单已经先入账，按幂等处理
            return false;
        }

        JsonNode snapshot = readSnapshot(order.getPlanSnapshot());
        String planName = snapshot.path("planName").asString(order.getPlanCode());
        int planType = snapshot.path("planType").asInt(1);
        int durationDays = snapshot.path("durationDays").asInt(0);

        if (order.getQuotaGain() != null && order.getQuotaGain() > 0) {
            quotaService.change(order.getUserId(), order.getQuotaGain(), QuotaService.TYPE_MEMBER_GRANT,
                    "PAY_" + orderNo, null, orderNo, "system", "购买" + planName, null);
        }

        if (planType == 1 && durationDays > 0) {
            LocalDateTime now = LocalDateTime.now();
            UserMember active = memberDao.findActive(order.getUserId(), now).orElse(null);
            LocalDateTime base = active != null && active.getExpireAt() != null
                    && active.getExpireAt().isAfter(now) ? active.getExpireAt() : now;
            LocalDateTime expireAt = base.plusDays(durationDays);
            if (active == null) {
                memberDao.insert(order.getUserId(), order.getPlanCode(), order.getPlanSnapshot(), now, expireAt,
                        orderNo, now);
            } else {
                memberDao.extend(active.getId(), order.getPlanCode(), order.getPlanSnapshot(), expireAt, orderNo, now);
            }
        }

        log.info("支付入账完成：orderNo={} userId={} plan={} quotaGain={}", orderNo, order.getUserId(),
                order.getPlanCode(), order.getQuotaGain());
        return true;
    }

    private JsonNode readSnapshot(String snapshot) {
        if (snapshot == null || snapshot.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(snapshot);
        } catch (Exception e) {
            log.warn("订单规格快照解析失败：{}", e.getMessage());
            return objectMapper.createObjectNode();
        }
    }
}

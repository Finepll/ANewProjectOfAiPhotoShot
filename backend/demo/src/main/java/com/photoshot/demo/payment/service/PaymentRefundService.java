package com.photoshot.demo.payment.service;

import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.payment.dao.PaymentOrderDao;
import com.photoshot.demo.payment.dao.RefundDao;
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
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/**
 * mock 退款闭环：订单、退款单、会员时长与未消费额度在同一事务内回滚。
 *
 * 该服务只在 mock 支付模式开放；真实退款仍需接入微信退款 API 与回调。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentRefundService {

    private static final DateTimeFormatter REFUND_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final PaymentOrderDao orderDao;
    private final UserMemberDao memberDao;
    private final RefundDao refundDao;
    private final QuotaService quotaService;
    private final WxPayGateway gateway;
    private final ObjectMapper objectMapper;

    /**
     * 对已支付的 mock 订单立即退款，并回收权益。
     *
     * @return true=本次真正退款；false=订单此前已退款（幂等）
     */
    @Transactional
    public boolean refundMock(long userId, String orderNo, String reasonCode, String reasonText) {
        if (!gateway.isMock()) {
            throw BizException.of(ErrorCodes.NO_PERMISSION, "当前不是 mock 支付环境");
        }
        PaymentOrder order = orderDao.findByOrderNo(orderNo)
                .orElseThrow(() -> BizException.of(ErrorCodes.ORDER_NOT_FOUND, "订单不存在"));
        if (!order.getUserId().equals(userId)) {
            throw BizException.of(ErrorCodes.NO_PERMISSION, "无权操作该订单");
        }
        if (order.getStatus() != null && order.getStatus() == 5) {
            return false;
        }
        if (!order.isPaid()) {
            throw BizException.of(ErrorCodes.ORDER_STATUS_INVALID, "仅已支付订单可以退款");
        }

        LocalDateTime now = LocalDateTime.now();
        int recycled = applyRefund(order, true);
        int quotaGain = order.getQuotaGain() == null ? 0 : order.getQuotaGain();

        String reason = clean(reasonCode, "用户申请");
        String text = clean(reasonText, reason);
        refundDao.insert(newRefundNo(now), orderNo, userId, order.getAmount(), reason, text,
                recycled < quotaGain ? 1 : 0, recycled, "MOCKREF" + System.currentTimeMillis(), now);

        log.info("mock 退款完成：orderNo={} userId={} recycled={}", orderNo, userId, recycled);
        return true;
    }

    /**
     * 退款终审：订单转已退款，并按 recycle 决定是否回收未消费额度与会员时长。
     * 后台审批与用户端 mock 退款共用这一段，保证两条入口口径一致。
     *
     * @return 实际回收的额度数
     */
    @Transactional
    public int applyRefund(PaymentOrder order, boolean recycle) {
        LocalDateTime now = LocalDateTime.now();
        int changed = orderDao.markRefunded(order.getOrderNo(), now);
        if (changed == 0) {
            throw BizException.of(ErrorCodes.ORDER_STATUS_INVALID,
                    "订单状态已变化，仅已支付订单可以退款，请刷新后重试");
        }
        if (!recycle) {
            return 0;
        }

        int quotaGain = order.getQuotaGain() == null ? 0 : order.getQuotaGain();
        int balance = quotaService.balanceOf(order.getUserId());
        int recycled = Math.min(Math.max(balance, 0), Math.max(quotaGain, 0));
        if (recycled > 0) {
            quotaService.change(order.getUserId(), -recycled, QuotaService.TYPE_REFUND_BACK,
                    "REF_" + order.getOrderNo(), null, order.getOrderNo(), "system",
                    "退款回收未消费额度", "可回收额度不足");
        }

        JsonNode snapshot = readSnapshot(order.getPlanSnapshot());
        int planType = snapshot.path("planType").asInt(1);
        int durationDays = snapshot.path("durationDays").asInt(0);
        if (planType == 1 && durationDays > 0) {
            UserMember active = memberDao.findActive(order.getUserId(), now).orElse(null);
            if (active != null) {
                LocalDateTime expireAt = active.getExpireAt();
                LocalDateTime newExpireAt = expireAt == null ? now : expireAt.minusDays(durationDays);
                memberDao.shortenOrRecycle(active.getId(), newExpireAt, now);
            }
        }
        return recycled;
    }

    private JsonNode readSnapshot(String snapshot) {
        if (snapshot == null || snapshot.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(snapshot);
        } catch (Exception e) {
            log.warn("退款时规格快照解析失败：{}", e.getMessage());
            return objectMapper.createObjectNode();
        }
    }

    private String clean(String value, String fallback) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty()) {
            text = fallback;
        }
        return text.length() > 300 ? text.substring(0, 300) : text;
    }

    private String newRefundNo(LocalDateTime now) {
        return "RF" + now.format(REFUND_TIME)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
    }
}

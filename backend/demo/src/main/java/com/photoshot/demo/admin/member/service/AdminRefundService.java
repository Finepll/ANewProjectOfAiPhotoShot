package com.photoshot.demo.admin.member.service;

import com.photoshot.demo.admin.service.AdminAuthService;
import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.payment.dao.PaymentOrderDao;
import com.photoshot.demo.payment.dao.RefundDao;
import com.photoshot.demo.payment.entity.PaymentOrder;
import com.photoshot.demo.payment.service.PaymentRefundService;
import com.photoshot.demo.payment.service.WxPayGateway;
import com.photoshot.demo.security.LoginUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 后台退款审批（F-ADM-07）。
 *
 * 状态机：
 *  - 1 待初审 -> 2 待复核（金额 >= 100 或权益已使用，必须二级复核）
 *  - 1 / 2 -> 4 已通过（调用统一退款服务，订单转已退款并按选择回收权益）
 *  - 1 / 2 -> 3 已驳回（必填理由）
 *
 * 当前课程验收环境只接通 mock 退款；真实微信退款 API 未接入时拒绝执行，
 * 避免界面显示“已退款”但资金未原路退回。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminRefundService {

    private final RefundDao refundDao;
    private final PaymentOrderDao orderDao;
    private final PaymentRefundService paymentRefundService;
    private final WxPayGateway gateway;
    private final AdminAuthService adminAuthService;
    private final ObjectMapper objectMapper;

    @Transactional
    public Map<String, Object> decide(String refundNo, String action, String opinion, Boolean recycle, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        RefundDao.RefundRecord refund = refundDao.findByNo(refundNo)
                .orElseThrow(() -> BizException.of(ErrorCodes.PARAM_INVALID, "退款单不存在"));
        if (refund.status() != 1 && refund.status() != 2) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "该退款单已结束，不能重复审批");
        }
        String text = opinion == null ? "" : opinion.trim();
        if (text.isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "审批意见 / 驳回理由不能为空");
        }

        String operate = action == null ? "" : action.trim().toUpperCase(Locale.ROOT);
        if ("REJECT".equals(operate)) {
            return reject(refund, operator, text, clientIp);
        }
        if (!"APPROVE".equals(operate)) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "审批动作仅支持 APPROVE 或 REJECT");
        }

        boolean needSecondReview = refund.amount().compareTo(BigDecimal.valueOf(100)) >= 0
                || refund.usedBenefit() == 1;
        if (refund.status() == 1 && needSecondReview) {
            int changed = refundDao.markReview(refundNo, operator.id(), LocalDateTime.now());
            if (changed == 0) {
                throw BizException.of(ErrorCodes.PARAM_INVALID, "退款单状态已变化，请刷新后重试");
            }
            audit("REFUND_REVIEW", refund, "APPROVE_REVIEW", text, clientIp);
            log.info("退款初审通过转复核 refundNo={} operator={}", refundNo, operator.name());
            return view("已转主管复核", refundNo, 2, 0, operator.name());
        }

        if (!gateway.isMock()) {
            throw BizException.of(ErrorCodes.NO_PERMISSION,
                    "当前未接入真实微信退款 API，不能执行退款；请保持 mock 支付模式或完成商户退款接入");
        }
        PaymentOrder order = orderDao.findByOrderNo(refund.orderNo())
                .orElseThrow(() -> BizException.of(ErrorCodes.ORDER_NOT_FOUND, "退款单关联订单不存在"));
        if (order.getStatus() == null || order.getStatus() != 2) {
            throw BizException.of(ErrorCodes.ORDER_STATUS_INVALID,
                    "订单当前状态不是已支付，不能重复退款；请刷新订单后核对");
        }

        boolean shouldRecycle = recycle == null || recycle;
        int recycled = paymentRefundService.applyRefund(order, shouldRecycle);
        LocalDateTime now = LocalDateTime.now();
        int changed = refundDao.markApproved(refundNo, operator.id(), recycled, refund.usedBenefit(),
                "MOCKADM" + System.currentTimeMillis(), now);
        if (changed == 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "退款单状态已变化，请刷新后重试");
        }
        audit("REFUND_APPROVE", refund, shouldRecycle ? "APPROVE_RECYCLE" : "APPROVE_KEEP", text, clientIp);
        log.info("退款审批通过 refundNo={} recycled={} operator={}", refundNo, recycled, operator.name());
        return view(shouldRecycle ? "退款通过并已回收权益" : "退款通过，权益保留", refundNo, 4, recycled,
                operator.name());
    }

    private Map<String, Object> reject(RefundDao.RefundRecord refund, LoginUser operator,
                                       String reason, String clientIp) {
        int changed = refundDao.markRejected(refund.refundNo(), operator.id(), reason, LocalDateTime.now());
        if (changed == 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "退款单状态已变化，请刷新后重试");
        }
        audit("REFUND_REJECT", refund, "REJECT", reason, clientIp);
        log.info("退款申请驳回 refundNo={} operator={}", refund.refundNo(), operator.name());
        return view("已驳回", refund.refundNo(), 3, 0, operator.name());
    }

    private void audit(String action, RefundDao.RefundRecord refund, String decision,
                       String opinion, String clientIp) {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("status", refund.status());
        before.put("refundNo", refund.refundNo());
        before.put("orderNo", refund.orderNo());
        before.put("amount", refund.amount());
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("decision", decision);
        after.put("opinion", opinion);
        adminAuthService.audit("REFUND", action, refund.refundNo(), toJson(before), toJson(after), clientIp);
    }

    private Map<String, Object> view(String message, String refundNo, int status, int recycled, String operator) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("refundNo", refundNo);
        map.put("status", status);
        map.put("statusText", status == 2 ? "待复核" : status == 3 ? "已驳回" : "已打款");
        map.put("quotaRecycled", recycled);
        map.put("operator", operator);
        map.put("message", message);
        return map;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("JSON 序列化失败", exception);
        }
    }
}

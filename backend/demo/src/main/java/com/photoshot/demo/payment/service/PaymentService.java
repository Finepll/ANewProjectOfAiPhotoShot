package com.photoshot.demo.payment.service;

import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.config.AppProperties;
import com.photoshot.demo.payment.dao.MemberPlanDao;
import com.photoshot.demo.payment.dao.PaymentOrderDao;
import com.photoshot.demo.payment.dao.UserMemberDao;
import com.photoshot.demo.payment.dao.WxUserDao;
import com.photoshot.demo.payment.dto.CreatePaymentRequest;
import com.photoshot.demo.payment.dto.MemberPlanView;
import com.photoshot.demo.payment.dto.MemberStatusView;
import com.photoshot.demo.payment.dto.PaymentOrderView;
import com.photoshot.demo.payment.entity.MemberPlan;
import com.photoshot.demo.payment.entity.PaymentOrder;
import com.photoshot.demo.payment.entity.UserMember;
import com.photoshot.demo.user.service.QuotaService;
import com.wechat.pay.java.service.payments.jsapi.model.PrepayWithRequestPaymentResponse;
import com.wechat.pay.java.service.payments.model.Transaction;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** 会员支付业务（F-PAY-02）：下单、查单、mock 支付、回调入账。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final DateTimeFormatter ORDER_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final AppProperties properties;
    private final MemberPlanDao planDao;
    private final PaymentOrderDao orderDao;
    private final UserMemberDao memberDao;
    private final WxUserDao wxUserDao;
    private final QuotaService quotaService;
    private final PaymentSettlementService settlementService;
    private final WxPayGateway gateway;
    private final ObjectMapper objectMapper;

    /* ---------------- 规格与会员状态 ---------------- */

    /** 已上架规格，按推荐与序号排序。 */
    public List<MemberPlanView> plans() {
        return planDao.listActive().stream().map(this::planView).toList();
    }

    /** 当前会员状态：无有效会员返回 active=false，但额度仍实时返回。 */
    public MemberStatusView memberStatus(long userId) {
        LocalDateTime now = LocalDateTime.now();
        UserMember member = memberDao.findActive(userId, now).orElse(null);
        int balance = quotaService.balanceOf(userId);
        if (member == null) {
            return new MemberStatusView(false, null, null, null, null, null, 0, balance,
                    List.of(), gateway.isMock());
        }
        JsonNode snapshot = readSnapshot(member.getPlanSnapshot());
        String planName = snapshot.path("planName").asString("");
        if (planName.isBlank()) {
            planName = snapshot.path("name").asString(member.getPlanCode());
        }
        List<String> benefits = benefits(snapshot.path("benefits"));
        if (benefits.isEmpty()) {
            benefits = planDao.findByCode(member.getPlanCode())
                    .map(plan -> benefits(plan.getBenefitsJson()))
                    .orElse(List.of());
        }
        int daysLeft = 0;
        if (member.getExpireAt() != null) {
            long minutes = Duration.between(now, member.getExpireAt()).toMinutes();
            daysLeft = (int) Math.max(0, Math.ceil(minutes / 1440.0));
        }
        return new MemberStatusView(true, member.getPlanCode(), planName, member.getEffectiveAt(),
                member.getExpireAt(), member.getOrderNo(), daysLeft, balance, benefits, gateway.isMock());
    }

    private MemberPlanView planView(MemberPlan plan) {
        String durationText = plan.getPlanType() != null && plan.getPlanType() == 2
                ? plan.getQuotaGain() + " 次额度 · 长期有效"
                : "有效 " + plan.getDurationDays() + " 天";
        return new MemberPlanView(
                plan.getPlanCode(),
                plan.getPlanName(),
                plan.getPlanType() == null ? 1 : plan.getPlanType(),
                plan.getPrice(),
                plan.getOriginPrice(),
                plan.getDurationDays() == null ? 0 : plan.getDurationDays(),
                durationText,
                plan.getQuotaGain() == null ? 0 : plan.getQuotaGain(),
                plan.getModelTier(),
                plan.getExportMaxEdge() == null ? 0 : plan.getExportMaxEdge(),
                benefits(plan.getBenefitsJson()),
                plan.getTag() == null ? "" : plan.getTag(),
                plan.getRecommend() != null && plan.getRecommend() == 1
        );
    }

    private List<String> benefits(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return List.of(objectMapper.readValue(json, String[].class));
        } catch (Exception e) {
            return List.of();
        }
    }

    private List<String> benefits(JsonNode node) {
        if (node == null || !node.isArray()) return List.of();
        try {
            return List.of(objectMapper.readValue(node.toString(), String[].class));
        } catch (Exception e) {
            return List.of();
        }
    }

    /* ---------------- openid ---------------- */

    public String bindOpenid(long userId, String code) {
        String openid;
        String unionid = null;
        if (gateway.isMock()) {
            openid = "mock-openid-" + userId;
        } else {
            if (code == null || code.isBlank()) {
                throw BizException.of(ErrorCodes.WX_OPENID_MISSING, "缺少微信登录 code");
            }
            WxPayGateway.WxSession session = gateway.exchangeCode(code);
            openid = session.openid();
            unionid = session.unionid();
        }
        wxUserDao.upsert(userId, openid, unionid, LocalDateTime.now());
        return openid;
    }

    /* ---------------- 下单 ---------------- */

    public PaymentOrderView create(long userId, CreatePaymentRequest request) {
        String planCode = request.planCode() == null ? "" : request.planCode().trim();
        String idempotentKey = request.idempotentKey() == null || request.idempotentKey().isBlank()
                ? "u" + userId + "-" + UUID.randomUUID()
                : request.idempotentKey().trim();
        if (idempotentKey.length() > 64) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "幂等键过长");
        }
        if (request.idempotentKey() != null && !request.idempotentKey().isBlank()) {
            PaymentOrder existing = orderDao.findByIdempotentKey(idempotentKey).orElse(null);
            if (existing != null) {
                if (!existing.getUserId().equals(userId)) {
                    throw BizException.of(ErrorCodes.IDEMPOTENT_CONFLICT, "订单幂等键冲突");
                }
                return view(existing);
            }
        }

        MemberPlan plan = planDao.findByCode(planCode)
                .filter(item -> item.getStatus() != null && item.getStatus() == 1)
                .orElseThrow(() -> BizException.of(ErrorCodes.PLAN_NOT_AVAILABLE, "该会员规格已下架"));
        int totalFen = toFen(plan.getPrice());
        if (totalFen <= 0) {
            throw BizException.of(ErrorCodes.PLAN_NOT_AVAILABLE, "会员规格价格异常");
        }

        LocalDateTime now = LocalDateTime.now();
        String orderNo = newOrderNo(now);
        PaymentOrder order = new PaymentOrder();
        order.setOrderNo(orderNo);
        order.setUserId(userId);
        order.setPlanCode(plan.getPlanCode());
        order.setPlanSnapshot(snapshot(plan));
        order.setAmount(plan.getPrice());
        order.setDiscountAmount(BigDecimal.ZERO);
        order.setStatus(0);
        order.setChannel("WECHAT");
        order.setIdempotentKey(idempotentKey);
        order.setExpireAt(now.plusMinutes(properties.getWxpay().getExpireMinutes()));
        order.setQuotaGain(plan.getQuotaGain());
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        orderDao.insert(order);

        if (gateway.isMock()) {
            orderDao.updatePrepayId(orderNo, "mock-" + orderNo, 1, now);
            return view(orderNo);
        }

        String openid = wxUserDao.findOpenid(userId).orElse(null);
        if (openid == null || openid.isBlank()) {
            if (request.code() == null || request.code().isBlank()) {
                throw BizException.of(ErrorCodes.WX_OPENID_MISSING, "请先授权微信登录后再支付");
            }
            openid = bindOpenid(userId, request.code());
        }

        try {
            PrepayWithRequestPaymentResponse response = gateway.prepay(orderNo,
                    properties.getWxpay().getDescriptionPrefix() + " · " + plan.getPlanName(),
                    totalFen, openid, order.getExpireAt());
            orderDao.updatePrepayId(orderNo, response.getPackageVal(), 1, LocalDateTime.now());
            Map<String, String> params = new LinkedHashMap<>();
            params.put("appId", response.getAppId());
            params.put("timeStamp", response.getTimeStamp());
            params.put("nonceStr", response.getNonceStr());
            params.put("package", response.getPackageVal());
            params.put("signType", response.getSignType());
            params.put("paySign", response.getPaySign());
            return view(orderNo, params);
        } catch (BizException e) {
            orderDao.markClosed(orderNo, LocalDateTime.now());
            throw e;
        } catch (Exception e) {
            orderDao.markClosed(orderNo, LocalDateTime.now());
            log.warn("微信支付下单失败：orderNo={} error={}", orderNo, e.getMessage());
            throw BizException.of(ErrorCodes.WX_PAY_FAIL, "微信支付下单失败，请稍后重试");
        }
    }

    /* ---------------- 本地 mock 支付成功 ---------------- */

    public PaymentOrderView mockSuccess(long userId, String orderNo) {
        if (!gateway.isMock()) {
            throw BizException.of(ErrorCodes.NO_PERMISSION, "当前不是 mock 支付环境");
        }
        PaymentOrder order = requireOwnedOrder(userId, orderNo);
        if (!order.isPending()) {
            return view(order);
        }
        settlementService.settle(orderNo, "MOCK" + System.currentTimeMillis(), LocalDateTime.now());
        return view(orderNo);
    }

    /* ---------------- 查询 / 列表 / 关闭 ---------------- */

    public PaymentOrderView query(long userId, String orderNo) {
        PaymentOrder order = requireOwnedOrder(userId, orderNo);
        if (!gateway.isMock() && order.isPending()) {
            refreshFromWechat(order);
        }
        return view(orderNo);
    }

    public List<PaymentOrderView> list(long userId, int limit) {
        return orderDao.listByUser(userId, limit).stream().map(this::view).toList();
    }

    public PaymentOrderView close(long userId, String orderNo) {
        PaymentOrder order = requireOwnedOrder(userId, orderNo);
        if (order.isPending()) {
            if (!gateway.isMock()) {
                try {
                    gateway.close(orderNo);
                } catch (Exception e) {
                    log.warn("关闭微信订单失败：orderNo={} error={}", orderNo, e.getMessage());
                }
            }
            orderDao.markClosed(orderNo, LocalDateTime.now());
        }
        return view(orderNo);
    }

    /* ---------------- 微信回调 ---------------- */

    public void handleNotify(String serial, String nonce, String signature, String timestamp, String body) {
        Transaction transaction;
        try {
            transaction = gateway.parseNotification(serial, nonce, signature, timestamp, body);
        } catch (Exception e) {
            log.warn("微信支付回调验签失败：{}", e.getMessage());
            throw new IllegalArgumentException("INVALID_SIGNATURE");
        }

        if (transaction.getTradeState() != Transaction.TradeStateEnum.SUCCESS) {
            log.info("微信支付回调非成功状态：outTradeNo={} state={}", transaction.getOutTradeNo(),
                    transaction.getTradeState());
            return;
        }
        PaymentOrder order = orderDao.findByOrderNo(transaction.getOutTradeNo())
                .orElseThrow(() -> new IllegalArgumentException("ORDER_NOT_FOUND"));
        verifyTransaction(order, transaction);
        settlementService.settle(order.getOrderNo(), transaction.getTransactionId(), LocalDateTime.now());
    }

    /* ---------------- 内部 ---------------- */

    private void refreshFromWechat(PaymentOrder order) {
        try {
            Transaction transaction = gateway.query(order.getOrderNo());
            if (transaction == null) {
                return;
            }
            if (transaction.getTradeState() == Transaction.TradeStateEnum.SUCCESS) {
                verifyTransaction(order, transaction);
                settlementService.settle(order.getOrderNo(), transaction.getTransactionId(), LocalDateTime.now());
            } else if (transaction.getTradeState() == Transaction.TradeStateEnum.CLOSED
                    || transaction.getTradeState() == Transaction.TradeStateEnum.REVOKED
                    || transaction.getTradeState() == Transaction.TradeStateEnum.PAYERROR) {
                orderDao.markClosed(order.getOrderNo(), LocalDateTime.now());
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("微信查单失败：orderNo={} error={}", order.getOrderNo(), e.getMessage());
        }
    }

    private void verifyTransaction(PaymentOrder order, Transaction transaction) {
        AppProperties.WxPay wx = properties.getWxpay();
        if (wx.getAppId() != null && !wx.getAppId().isBlank()
                && !wx.getAppId().equals(transaction.getAppid())) {
            throw new IllegalArgumentException("APPID_MISMATCH");
        }
        if (wx.getMchId() != null && !wx.getMchId().isBlank()
                && !wx.getMchId().equals(transaction.getMchid())) {
            throw new IllegalArgumentException("MCHID_MISMATCH");
        }
        if (transaction.getAmount() == null || transaction.getAmount().getTotal() == null
                || transaction.getAmount().getTotal() != toFen(order.getAmount())) {
            throw new IllegalArgumentException("AMOUNT_MISMATCH");
        }
    }

    private PaymentOrder requireOwnedOrder(long userId, String orderNo) {
        PaymentOrder order = orderDao.findByOrderNo(orderNo)
                .orElseThrow(() -> BizException.of(ErrorCodes.ORDER_NOT_FOUND, "订单不存在"));
        if (!order.getUserId().equals(userId)) {
            throw BizException.of(ErrorCodes.NO_PERMISSION, "无权查看该订单");
        }
        return order;
    }

    private PaymentOrderView view(String orderNo) {
        PaymentOrder order = orderDao.findByOrderNo(orderNo)
                .orElseThrow(() -> BizException.of(ErrorCodes.ORDER_NOT_FOUND, "订单不存在"));
        return view(order, null);
    }

    private PaymentOrderView view(PaymentOrder order) {
        return view(order, null);
    }

    private PaymentOrderView view(String orderNo, Map<String, String> payment) {
        PaymentOrder order = orderDao.findByOrderNo(orderNo)
                .orElseThrow(() -> BizException.of(ErrorCodes.ORDER_NOT_FOUND, "订单不存在"));
        return view(order, payment);
    }

    private PaymentOrderView view(PaymentOrder order, Map<String, String> payment) {
        JsonNode snapshot = readSnapshot(order.getPlanSnapshot());
        String planName = snapshot.path("planName").asString(order.getPlanCode());
        LocalDateTime now = LocalDateTime.now();
        UserMember member = memberDao.findActive(order.getUserId(), now).orElse(null);
        return new PaymentOrderView(
                order.getOrderNo(),
                order.getPlanCode(),
                planName,
                order.getAmount(),
                order.getStatus() == null ? 0 : order.getStatus(),
                statusText(order.getStatus()),
                order.getChannel(),
                order.getChannelTradeNo(),
                order.getCreatedAt(),
                order.getPaidAt(),
                order.getQuotaGain() == null ? 0 : order.getQuotaGain(),
                quotaService.balanceOf(order.getUserId()),
                member != null,
                member == null ? null : readSnapshot(member.getPlanSnapshot()).path("planName").asString(member.getPlanCode()),
                member == null ? null : member.getExpireAt(),
                gateway.isMock(),
                payment
        );
    }

    private String statusText(Integer status) {
        if (status == null) {
            return "未知";
        }
        return switch (status) {
            case 0 -> "待支付";
            case 1 -> "支付中";
            case 2 -> "已支付";
            case 3 -> "已关闭";
            case 4 -> "退款中";
            case 5 -> "已退款";
            default -> "未知";
        };
    }

    private String snapshot(MemberPlan plan) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("planCode", plan.getPlanCode());
        map.put("planName", plan.getPlanName());
        map.put("planType", plan.getPlanType());
        map.put("price", plan.getPrice());
        map.put("durationDays", plan.getDurationDays());
        map.put("quotaGain", plan.getQuotaGain());
        map.put("modelTier", plan.getModelTier());
        map.put("exportMaxEdge", plan.getExportMaxEdge());
        map.put("benefits", benefits(plan.getBenefitsJson()));
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception e) {
            throw new IllegalStateException("订单快照序列化失败", e);
        }
    }

    private JsonNode readSnapshot(String snapshot) {
        if (snapshot == null || snapshot.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(snapshot);
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    private int toFen(BigDecimal amount) {
        return amount.movePointRight(2).intValueExact();
    }

    private String newOrderNo(LocalDateTime now) {
        return "AP" + now.format(ORDER_TIME) + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
    }
}

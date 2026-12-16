package com.photoshot.demo.admin.member.service;

import com.photoshot.demo.admin.member.dao.AdminMemberPlanDao;
import com.photoshot.demo.admin.member.dto.MemberPlanUpsertRequest;
import com.photoshot.demo.admin.service.AdminAuthService;
import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.payment.entity.MemberPlan;
import com.photoshot.demo.security.LoginUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 会员规格管理（F-ADM-05）。
 *
 * 口径：
 *  - 规格编号创建后不可修改，历史订单保存的是 code + 快照；
 *  - 会员档位只保留两档：STANDARD=普通会员，HIGH=超级会员；
 *  - 已产生订单或会员记录的规格不允许物理删除，只能下架；
 *  - 所有写操作写 sys_operation_log。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminMemberPlanService {

    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter INPUT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter INPUT_SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Set<String> TIERS = Set.of("STANDARD", "HIGH");

    private final AdminMemberPlanDao planDao;
    private final AdminAuthService adminAuthService;
    private final ObjectMapper objectMapper;

    public List<Map<String, Object>> list() {
        return planDao.listAll().stream().map(this::view).toList();
    }

    @Transactional
    public Map<String, Object> create(MemberPlanUpsertRequest request, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        MemberPlan plan = new MemberPlan();
        apply(plan, request);
        plan.setPlanCode(resolveNewCode(plan.getModelTier()));
        if (planDao.codeExists(plan.getPlanCode())) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "该档位规格已存在，请直接编辑现有规格");
        }

        LocalDateTime now = LocalDateTime.now();
        planDao.insert(plan, operator.name(), now);
        MemberPlan saved = planDao.findByCode(plan.getPlanCode())
                .orElseThrow(() -> BizException.of(ErrorCodes.INTERNAL_ERROR, "规格保存后读取失败"));

        adminAuthService.audit("MEMBER", "MEMBER_PLAN_CREATE", saved.getPlanCode(),
                null, toJson(snapshot(saved)), clientIp);
        log.info("会员规格创建 code={} operator={}", saved.getPlanCode(), operator.name());
        return view(saved);
    }

    @Transactional
    public Map<String, Object> update(String planCode, MemberPlanUpsertRequest request, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        MemberPlan before = requirePlan(planCode);
        String requestedTier = request.modelTier() == null ? "" : request.modelTier().trim().toUpperCase(Locale.ROOT);
        if (!before.getModelTier().equalsIgnoreCase(requestedTier)) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "会员档位创建后不可修改，请在另一档位新增规格");
        }
        if (request.planCode() != null && !request.planCode().isBlank()
                && !planCode.equalsIgnoreCase(request.planCode().trim())) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "规格编号创建后不可修改");
        }

        MemberPlan plan = new MemberPlan();
        plan.setPlanCode(before.getPlanCode());
        apply(plan, request);

        int updated = planDao.update(plan, operator.name(), LocalDateTime.now());
        if (updated == 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "规格不存在或已被删除");
        }
        MemberPlan after = requirePlan(planCode);
        adminAuthService.audit("MEMBER", "MEMBER_PLAN_UPDATE", planCode,
                toJson(snapshot(before)), toJson(snapshot(after)), clientIp);
        log.info("会员规格更新 code={} operator={}", planCode, operator.name());
        return view(after);
    }

    @Transactional
    public Map<String, Object> updateStatus(String planCode, int status, String reason, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        MemberPlan before = requirePlan(planCode);
        int normalized = status == 1 ? 1 : 0;
        int updated = planDao.updateStatus(planCode, normalized, operator.name(), LocalDateTime.now());
        if (updated == 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "规格不存在或已被删除");
        }
        MemberPlan after = requirePlan(planCode);
        Map<String, Object> beforeJson = snapshot(before);
        beforeJson.put("reason", reason == null ? "" : reason.trim());
        adminAuthService.audit("MEMBER", normalized == 1 ? "MEMBER_PLAN_ON" : "MEMBER_PLAN_OFF",
                planCode, toJson(beforeJson), toJson(snapshot(after)), clientIp);
        log.info("会员规格上下架 code={} status={} operator={}", planCode, normalized, operator.name());
        return view(after);
    }

    @Transactional
    public void delete(String planCode, String reason, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        MemberPlan before = requirePlan(planCode);
        long orders = planDao.countOrders(planCode);
        long memberships = planDao.countMemberships(planCode);
        if (orders > 0 || memberships > 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID,
                    "该规格已产生 " + orders + " 笔订单、" + memberships + " 条会员记录，不能删除；请改为下架");
        }
        planDao.deleteByCode(planCode);
        Map<String, Object> beforeJson = snapshot(before);
        beforeJson.put("reason", reason == null ? "" : reason.trim());
        adminAuthService.audit("MEMBER", "MEMBER_PLAN_DELETE", planCode,
                toJson(beforeJson), null, clientIp);
        log.info("会员规格删除 code={} operator={}", planCode, operator.name());
    }

    /* ---------------- 内部 ---------------- */

    private MemberPlan requirePlan(String planCode) {
        String code = planCode == null ? "" : planCode.trim().toUpperCase(Locale.ROOT);
        return planDao.findByCode(code)
                .orElseThrow(() -> BizException.of(ErrorCodes.PARAM_INVALID, "会员规格不存在"));
    }

    private String resolveNewCode(String tier) {
        return "HIGH".equalsIgnoreCase(tier) ? "PL-HIGH" : "PL-STD";
    }

    private void apply(MemberPlan plan, MemberPlanUpsertRequest request) {
        String name = request.planName() == null ? "" : request.planName().trim();
        if (name.isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "请填写规格名称");
        }
        BigDecimal price = request.price();
        BigDecimal origin = request.originPrice() == null ? BigDecimal.ZERO : request.originPrice();
        if (price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "售价必须大于 0 元");
        }
        if (origin.compareTo(price) < 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "原价不能低于售价");
        }

        int type = request.planType() == null ? 1 : request.planType();
        if (type != 1) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "会员仅保留普通 / 超级两档按天规格，不再提供单次包");
        }
        int durationDays = request.durationDays() == null ? 0 : request.durationDays();
        int quotaGain = request.quotaGain() == null ? 0 : request.quotaGain();
        if (type == 1 && durationDays <= 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "按天会员的有效天数必须大于 0");
        }
        if (type == 2 && durationDays != 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "单次包不设置有效天数");
        }
        if (type == 2 && quotaGain <= 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "单次包至少赠送 1 次额度");
        }

        String tier = request.modelTier() == null ? "" : request.modelTier().trim().toUpperCase(Locale.ROOT);
        if (!TIERS.contains(tier)) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "会员档位仅支持普通（STANDARD）或超级（HIGH）");
        }

        LinkedHashSet<String> benefits = new LinkedHashSet<>();
        if (request.benefits() != null) {
            for (String item : request.benefits()) {
                String text = item == null ? "" : item.trim();
                if (!text.isEmpty()) {
                    benefits.add(text);
                }
            }
        }
        if (benefits.isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "至少配置一项会员权益");
        }

        plan.setPlanName(name);
        plan.setPlanType(type);
        plan.setPrice(price);
        plan.setOriginPrice(origin);
        plan.setDurationDays(durationDays);
        plan.setQuotaGain(quotaGain);
        plan.setModelTier(tier);
        plan.setExportMaxEdge(request.exportMaxEdge() == null ? 2400 : request.exportMaxEdge());
        plan.setBenefitsJson(toJson(new ArrayList<>(benefits)));
        plan.setUpgradePolicy(blankToDefault(request.upgradePolicy(), "不支持折算升级"));
        plan.setTag(blankToDefault(request.tag(), ""));
        plan.setRecommend(request.recommend() ? 1 : 0);
        plan.setStatus(request.status() ? 1 : 0);
        plan.setEffectiveAt(parseTime(request.effectiveAt()));
    }

    private LocalDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        try {
            return LocalDateTime.parse(text, INPUT_TIME);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(text, INPUT_SECONDS);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(text);
        } catch (DateTimeParseException exception) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "生效时间格式应为 yyyy-MM-dd HH:mm");
        }
    }

    private String blankToDefault(String value, String fallback) {
        String text = value == null ? "" : value.trim();
        return text.isEmpty() ? fallback : text;
    }

    private Map<String, Object> view(MemberPlan plan) {
        return map(
                "id", plan.getPlanCode(),
                "planCode", plan.getPlanCode(),
                "name", plan.getPlanName(),
                "planName", plan.getPlanName(),
                "type", plan.getPlanType() != null && plan.getPlanType() == 1 ? "订阅" : "计次",
                "planType", plan.getPlanType(),
                "price", plan.getPrice(),
                "origin", plan.getOriginPrice(),
                "originPrice", plan.getOriginPrice(),
                "durationDays", plan.getDurationDays(),
                "quotaGain", plan.getQuotaGain(),
                "modelTier", plan.getModelTier(),
                "tier", tierLabel(plan.getModelTier()),
                "exportMaxEdge", plan.getExportMaxEdge(),
                "benefits", benefits(plan.getBenefitsJson()),
                "upgrade", plan.getUpgradePolicy(),
                "tag", plan.getTag(),
                "recommend", plan.getRecommend() != null && plan.getRecommend() == 1,
                "status", plan.getStatus() != null && plan.getStatus() == 1,
                "effectiveAt", plan.getEffectiveAt() == null ? null : DISPLAY_TIME.format(plan.getEffectiveAt()),
                "version", plan.getVersion(),
                "updatedBy", plan.getUpdatedBy(),
                "updatedAt", plan.getUpdatedAt() == null ? null : DISPLAY_TIME.format(plan.getUpdatedAt())
        );
    }

    private Map<String, Object> snapshot(MemberPlan plan) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("planCode", plan.getPlanCode());
        map.put("planName", plan.getPlanName());
        map.put("planType", plan.getPlanType());
        map.put("price", plan.getPrice());
        map.put("originPrice", plan.getOriginPrice());
        map.put("durationDays", plan.getDurationDays());
        map.put("quotaGain", plan.getQuotaGain());
        map.put("modelTier", plan.getModelTier());
        map.put("exportMaxEdge", plan.getExportMaxEdge());
        map.put("benefits", benefits(plan.getBenefitsJson()));
        map.put("upgradePolicy", plan.getUpgradePolicy());
        map.put("tag", plan.getTag());
        map.put("recommend", plan.getRecommend());
        map.put("status", plan.getStatus());
        map.put("effectiveAt", plan.getEffectiveAt() == null ? null
                : DISPLAY_TIME.format(plan.getEffectiveAt()));
        map.put("version", plan.getVersion());
        return map;
    }

    private List<String> benefits(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return List.of(objectMapper.readValue(json, String[].class));
        } catch (Exception exception) {
            return List.of();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("JSON 序列化失败", exception);
        }
    }

    private static String tierLabel(String tier) {
        return "HIGH".equalsIgnoreCase(tier) ? "超级会员" : "普通会员";
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return map;
    }
}

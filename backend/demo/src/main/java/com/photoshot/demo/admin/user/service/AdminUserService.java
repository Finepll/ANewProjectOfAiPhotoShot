package com.photoshot.demo.admin.user.service;

import com.photoshot.demo.admin.service.AdminAuthService;
import com.photoshot.demo.admin.user.dto.UserQuotaAdjustRequest;
import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import com.photoshot.demo.security.LoginUser;
import com.photoshot.demo.user.dao.AppUserDao;
import com.photoshot.demo.user.entity.AppUser;
import com.photoshot.demo.user.service.QuotaService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 用户封禁 / 解封与额度调整（F-ADM-02）。
 * 写操作全部落库并写操作审计；解封后用户需重新签署肖像权协议。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminUserService {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final AppUserDao appUserDao;
    private final QuotaService quotaService;
    private final ObjectMapper objectMapper;
    private final AdminAuthService adminAuthService;

    @Transactional
    public Map<String, Object> updateStatus(long userId, int status, String reason, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        AppUser before = requireUser(userId);
        int normalized = status == 1 ? 1 : 0;
        String cleanReason = reason == null ? "" : reason.trim();
        if (normalized == 0 && cleanReason.isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "封禁必须填写原因");
        }

        appUserDao.updateStatus(userId, normalized, cleanReason, operator.id(), LocalDateTime.now());
        AppUser after = requireUser(userId);
        adminAuthService.audit("USER", normalized == 0 ? "USER_BAN" : "USER_UNBAN",
                String.valueOf(userId), toJson(userSnapshot(before)), toJson(userSnapshot(after)), clientIp);
        log.info("用户状态变更 userId={} status={} operator={}", userId, normalized, operator.name());
        return map(
                "userId", userId,
                "status", normalized,
                "statusText", normalized == 1 ? "正常" : "封禁",
                "banReason", after.getBanReason()
        );
    }

    @Transactional
    public Map<String, Object> adjustQuota(long userId, UserQuotaAdjustRequest request, String clientIp) {
        LoginUser operator = adminAuthService.requireOperator();
        AppUser user = requireUser(userId);
        int delta = request.delta();
        if (delta == 0) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "调整额度不能为 0");
        }
        String reason = request.reason() == null ? "" : request.reason().trim();
        if (reason.isEmpty()) {
            throw BizException.of(ErrorCodes.PARAM_INVALID, "额度调整必须填写原因");
        }

        int beforeBalance = quotaService.balanceOf(userId);
        String bizNo = "ADJ" + LocalDateTime.now().format(STAMP)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
        int afterBalance = quotaService.change(userId, delta, QuotaService.TYPE_ADMIN_ADJUST,
                bizNo, null, null, operator.name(), reason,
                delta < 0 ? "当前余额不足，最多扣减 " + beforeBalance + " 张" : null);

        Map<String, Object> before = map("userId", userId, "account", user.accountMasked(),
                "quota", beforeBalance);
        Map<String, Object> after = map("userId", userId, "account", user.accountMasked(),
                "quota", afterBalance, "delta", delta, "reason", reason, "flowNo", bizNo);
        adminAuthService.audit("QUOTA", "QUOTA_ADJUST", String.valueOf(userId),
                toJson(before), toJson(after), clientIp);
        log.info("额度调整 userId={} delta={} balance={} flowNo={} operator={}",
                userId, delta, afterBalance, bizNo, operator.name());
        return map(
                "userId", userId,
                "delta", delta,
                "balance", afterBalance,
                "flowNo", bizNo,
                "operator", operator.name()
        );
    }

    private AppUser requireUser(long userId) {
        return appUserDao.findById(userId)
                .orElseThrow(() -> BizException.of(ErrorCodes.PARAM_INVALID, "用户不存在"));
    }

    private Map<String, Object> userSnapshot(AppUser user) {
        return map("id", user.getId(), "account", user.accountMasked(),
                "status", user.getStatus(), "banReason", user.getBanReason() == null ? "" : user.getBanReason());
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

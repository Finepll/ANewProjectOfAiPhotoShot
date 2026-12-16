package com.photoshot.demo.admin.read;

import tools.jackson.databind.ObjectMapper;
import com.photoshot.demo.admin.read.AdminReadDao.CloudTaskRow;
import com.photoshot.demo.admin.read.AdminReadDao.ConsentRow;
import com.photoshot.demo.admin.read.AdminReadDao.DailyStatRow;
import com.photoshot.demo.admin.read.AdminReadDao.IdSpecRow;
import com.photoshot.demo.admin.read.AdminReadDao.MembershipDetailRow;
import com.photoshot.demo.admin.read.AdminReadDao.MembershipRow;
import com.photoshot.demo.admin.read.AdminReadDao.ModelPackageRow;
import com.photoshot.demo.admin.read.AdminReadDao.OrderRow;
import com.photoshot.demo.admin.read.AdminReadDao.PlanRow;
import com.photoshot.demo.admin.read.AdminReadDao.QuotaFlowRow;
import com.photoshot.demo.admin.read.AdminReadDao.RefundRow;
import com.photoshot.demo.admin.read.AdminReadDao.StickerItemRow;
import com.photoshot.demo.admin.read.AdminReadDao.StickerPackRow;
import com.photoshot.demo.admin.read.AdminReadDao.TemplateRow;
import com.photoshot.demo.admin.read.AdminReadDao.UserRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 管理后台只读聚合服务。
 *
 * <p>数据库里没有端侧生成明细（合规要求不落库），所以看板只统计云端任务，
 * 不伪造“端侧生成量”；页面上的空值也保留为空，不拿演示数据补齐。</p>
 */
@Service
@RequiredArgsConstructor
public class AdminReadService {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("MM-dd");

    private static final Set<Integer> PAID_EVER = Set.of(2, 4, 5);

    private final AdminReadDao dao;
    private final ObjectMapper objectMapper;

    public Map<String, Object> dashboard() {
        List<DailyStatRow> stats = last14Stats();
        List<TemplateRow> templates = dao.listTemplates();
        List<CloudTaskRow> tasks = dao.listCloudTasks();
        List<RefundRow> refunds = dao.listRefunds();
        List<PlanRow> plans = dao.listPlans();

        DailyStatRow today = stats.get(stats.size() - 1);
        DailyStatRow yesterday = stats.get(stats.size() - 2);
        long pendingRefund = refunds.stream().filter(r -> r.status() == 1 || r.status() == 2).count();
        long failedTasks = tasks.stream().filter(t -> t.status() == 3).count();

        double todayRate = rate(today.cloudSuccessCnt(), today.cloudTaskCount());
        double yesterdayRate = rate(yesterday.cloudSuccessCnt(), yesterday.cloudTaskCount());

        List<Map<String, Object>> kpis = List.of(
                kpi("gen", "今日云任务", today.cloudTaskCount(), "次", "Cloudy", "primary",
                        delta(today.cloudTaskCount(), yesterday.cloudTaskCount()), "端侧生成不落库"),
                kpi("success", "云端成功率", round1(todayRate), "%", "CircleCheckFilled", "warm",
                        round1(todayRate - yesterdayRate), "成功 / 总任务", true),
                kpi("user", "今日新增用户", today.newUserCount(), "人", "UserFilled", "accent",
                        delta(today.newUserCount(), yesterday.newUserCount()), "首次登录即注册"),
                kpi("income", "今日会员收入", today.orderAmount(), "元", "Wallet", "primary",
                        delta(today.orderAmount().doubleValue(), yesterday.orderAmount().doubleValue()), "已支付订单"),
                kpi("refund", "待处理退款", pendingRefund, "笔", "RefreshLeft", "accent",
                        delta(pendingRefund, countRefundsBeforeToday(refunds)), "待初审 + 待复核", false, true),
                kpi("failed", "失败待重试", failedTasks, "个", "WarningFilled", "light",
                        delta(failedTasks, tasks.stream().filter(t -> t.status() == 3
                                && t.createdAt() != null && t.createdAt().toLocalDate().isBefore(LocalDate.now())).count()),
                        "云端任务", false, true)
        );

        Map<String, Long> categories = templates.stream().collect(Collectors.groupingBy(
                TemplateRow::category, LinkedHashMap::new, Collectors.counting()));
        List<Map<String, Object>> categoryDist = categories.entrySet().stream()
                .map(e -> map("name", e.getKey(), "value", e.getValue()))
                .toList();

        List<Map<String, Object>> hotTemplates = templates.stream()
                .sorted(Comparator.comparingInt(TemplateRow::referencedCount).reversed())
                .limit(8)
                .map(t -> map("name", t.name(), "value", t.referencedCount()))
                .toList();

        Map<String, Long> statusCounts = tasks.stream().collect(Collectors.groupingBy(
                t -> statusLabel(t.status()), LinkedHashMap::new, Collectors.counting()));
        List<Map<String, Object>> taskStatusDist = statusCounts.entrySet().stream()
                .map(e -> map("name", e.getKey(), "value", e.getValue()))
                .toList();

        long risky = templates.stream().filter(t -> t.copyrightSource().contains("待补充")).count();
        PlanRow upcoming = plans.stream()
                .filter(p -> p.effectiveAt() != null && p.effectiveAt().isAfter(LocalDateTime.now()))
                .min(Comparator.comparing(PlanRow::effectiveAt)).orElse(null);
        List<Map<String, Object>> todo = List.of(
                todo(1, "accent", pendingRefund + " 笔退款申请待处理", "/member/refunds", "实时"),
                todo(2, "warm", risky + " 个素材缺少版权来源登记", "/templates", "实时"),
                todo(3, "primary", failedTasks + " 个云任务失败待重试", "/cloud-tasks", "实时"),
                todo(4, "mute", upcoming == null ? "暂无待生效的规格调整"
                        : "「" + upcoming.name() + "」权益配置将于 " + upcoming.effectiveAt().format(SHORT_DATE) + " 生效",
                        "/member/plans", "实时")
        );

        Map<String, Object> trend = map(
                "days", stats.stream().map(s -> s.statDate().format(SHORT_DATE)).toList(),
                "generated", stats.stream().map(DailyStatRow::cloudTaskCount).toList(),
                "success", stats.stream().map(DailyStatRow::cloudSuccessCnt).toList(),
                "successRate", stats.stream().map(s -> round1(rate(s.cloudSuccessCnt(), s.cloudTaskCount()))).toList(),
                "revenue", stats.stream().map(DailyStatRow::orderAmount).toList()
        );

        return map(
                "kpis", kpis,
                "trend", trend,
                "categoryDist", categoryDist,
                "hotTemplates", hotTemplates,
                "taskStatusDist", taskStatusDist,
                "todo", todo
        );
    }

    public Map<String, Object> templates() {
        List<TemplateRow> templates = dao.listTemplates();
        List<IdSpecRow> specs = dao.listIdSpecs();
        List<StickerPackRow> stickers = dao.listStickerPacks();
        List<StickerItemRow> stickerItems = dao.listStickerItems();
        List<ModelPackageRow> packages = dao.listModelPackages();

        List<Map<String, Object>> templateRows = templates.stream().map(t -> map(
                "id", t.code(), "name", t.name(), "category", t.category(), "theme", t.sceneDesc(),
                "size", t.sizeMb(), "copyright", t.copyrightSource(), "status", t.status() == 1,
                "updated", t.updatedAt() == null ? "—" : t.updatedAt().format(DATE),
                "spec", t.specText(), "tags", splitTags(t.tags()), "referenced", t.referencedCount(),
                "cover", t.coverTone(), "assets", t.assetDesc(), "blur", t.supportBlur() == 1,
                "stylize", t.supportStylize() == 1, "previewKey", t.previewKey(),
                "previewUrl", t.previewUrl(), "coverUrl", t.previewUrl(), "sort", t.sortNo()
        )).toList();

        List<Map<String, Object>> specRows = specs.stream().map(s -> map(
                "id", s.code(), "name", s.name(), "sizeMm", s.sizeMm(), "px", s.sizePx(),
                "headRatio", percentHead(s.headRatio()), "margin", "—", "allowColor", s.formal() == 0,
                "status", s.status() == 1, "usage", s.usageTags()
        )).toList();

        List<Map<String, Object>> stickerRows = stickers.stream().map(s -> map(
                "id", s.code(), "name", s.name(), "pack", "图像贴纸", "count", s.stickerCount(),
                "size", s.sizeMb(), "status", s.status() == 1,
                "updated", s.updatedAt() == null ? "—" : s.updatedAt().format(DATE)
        )).toList();

        List<Map<String, Object>> stickerItemRows = stickerItems.stream().map(s -> map(
                "id", s.code(), "name", s.name(), "objectKey", s.objectKey(), "imageUrl", s.imageUrl(),
                "url", s.imageUrl(), "sort", s.sortNo(), "status", s.status() == 1,
                "updated", s.updatedAt() == null ? "—" : s.updatedAt().format(DATE)
        )).toList();

        List<Map<String, Object>> packageRows = packages.stream().map(p -> map(
                "id", p.code(), "name", p.name(), "style", capabilityLabel(p.capability()),
                "models", p.code() + " " + p.version(), "size", p.sizeMb(), "status", p.status() == 1,
                "copyright", p.bundleInApp() == 1 ? "随包内置" : "按需下载",
                "updated", p.updatedAt() == null ? "—" : p.updatedAt().format(DATE)
        )).toList();

        List<String> categories = new ArrayList<>();
        categories.add("全部");
        templates.stream().map(TemplateRow::category).distinct().forEach(categories::add);

        long enabledSpecs = specs.stream().filter(s -> s.status() == 1).count();
        List<Map<String, Object>> specStatus = List.of(
                map("name", "启用中", "value", enabledSpecs),
                map("name", "已停用", "value", Math.max(0, specs.size() - enabledSpecs))
        );

        return map("templates", templateRows, "templateCategories", categories, "idSpecs", specRows,
                "stickers", stickerRows, "stickerItems", stickerItemRows, "themePacks", packageRows,
                "specStatus", specStatus);
    }

    public Map<String, Object> users() {
        List<UserRow> users = dao.listUsers();
        List<MembershipDetailRow> memberships = dao.listMemberships();
        List<ConsentRow> consents = dao.listConsents();
        List<DailyStatRow> stats = last14Stats();

        Map<Long, MembershipDetailRow> activeMembership = new LinkedHashMap<>();
        memberships.stream()
                .filter(m -> m.expireAt() == null || m.expireAt().isAfter(LocalDateTime.now()))
                .forEach(m -> activeMembership.put(m.userId(), m));

        Map<Long, List<ConsentRow>> consentsByUser = consents.stream()
                .collect(Collectors.groupingBy(ConsentRow::userId));

        List<Map<String, Object>> rows = users.stream().map(u -> {
            MembershipDetailRow membership = activeMembership.get(u.id());
            List<Map<String, Object>> grants = consentsByUser.getOrDefault(u.id(), List.of()).stream()
                    .map(c -> map(
                            "ability", agreementLabel(c.agreementCode()),
                            "signedAt", format(c.signedAt()),
                            "status", c.status() == 1 ? "已签署" : "已撤回"
                    )).toList();
            return map(
                    "id", publicUserId(u.id()), "rawId", u.id(),
                    "phone", firstNonBlank(u.phoneMasked(), u.emailMasked(), "—"),
                    "nick", u.nickname(), "registered", format(u.registerAt()),
                    "quota", u.balance(), "member", membership == null ? "无" : membership.planName(),
                    "status", u.status() == 1 ? "正常" : "封禁",
                    "lastActive", relative(u.lastLoginAt()), "orders", u.orderCount(), "tasks", u.taskCount(),
                    "grants", grants
            );
        }).toList();

        long memberCount = activeMembership.size();
        long monthNew = users.stream().filter(u -> u.registerAt() != null
                        && u.registerAt().getYear() == LocalDate.now().getYear()
                        && u.registerAt().getMonthValue() == LocalDate.now().getMonthValue())
                .count();
        long banned = users.stream().filter(u -> u.status() == 0).count();
        Map<String, Object> userStats = map(
                "total", users.size(), "monthNew", monthNew, "member", memberCount, "banned", banned
        );

        Map<LocalDate, Long> memberByDay = memberships.stream()
                .filter(m -> m.effectiveAt() != null)
                .collect(Collectors.groupingBy(m -> m.effectiveAt().toLocalDate(), Collectors.counting()));
        Map<String, Object> growth = map(
                "days", stats.stream().map(s -> s.statDate().format(SHORT_DATE)).toList(),
                "newUsers", stats.stream().map(DailyStatRow::newUserCount).toList(),
                "members", stats.stream().map(s -> memberByDay.getOrDefault(s.statDate(), 0L)).toList()
        );

        Map<Long, Integer> balanceByUser = users.stream().collect(Collectors.toMap(
                UserRow::id, UserRow::balance, (a, b) -> a, LinkedHashMap::new));
        long zero = 0, oneToFive = 0, sixToTwenty = 0, aboveTwenty = 0;
        for (Long userId : activeMembership.keySet()) {
            int balance = balanceByUser.getOrDefault(userId, 0);
            if (balance <= 0) zero++;
            else if (balance <= 5) oneToFive++;
            else if (balance <= 20) sixToTwenty++;
            else aboveTwenty++;
        }
        List<Map<String, Object>> quotaDistribution = List.of(
                map("name", "额度 0（已耗尽）", "value", zero),
                map("name", "额度 1~5", "value", oneToFive),
                map("name", "额度 6~20", "value", sixToTwenty),
                map("name", "额度 21 以上", "value", aboveTwenty)
        );

        return map("users", rows, "userStats", userStats, "growth", growth,
                "quotaDistribution", quotaDistribution);
    }

    public List<Map<String, Object>> quotaFlows(long userId) {
        return dao.listQuotaFlows().stream()
                .filter(f -> f.userId() == userId)
                .map(f -> map(
                        "time", format(f.createdAt()),
                        "type", quotaChangeLabel(f.changeType()),
                        "amount", f.delta(),
                        "balance", f.balanceAfter(),
                        "remark", f.remark(),
                        "operator", f.operator(),
                        "flowNo", f.bizNo()
                )).toList();
    }

    public Map<String, Object> memberPlans() {
        List<PlanRow> plans = dao.listPlans();
        List<OrderRow> orders = dao.listOrders();
        List<UserRow> users = dao.listUsers();
        long memberCount = dao.listActiveMemberships().stream().map(MembershipRow::userId).distinct().count();

        List<Map<String, Object>> planRows = plans.stream().map(p -> {
            List<OrderRow> planOrders = orders.stream()
                    .filter(o -> Objects.equals(o.planCode(), p.code()) && PAID_EVER.contains(o.status()))
                    .toList();
            String grant = p.type() == 1 ? p.durationDays() + " 天" : p.quotaGain() + " 张";
            String duration = p.type() == 1 ? p.durationDays() + " 天" : "计次包";
            return map(
                    "planCode", p.code(), "planName", p.name(), "planType", p.type(),
                    "durationDays", p.durationDays(), "quotaGain", p.quotaGain(),
                    "modelTier", p.modelTier(),
                    "tier", "HIGH".equalsIgnoreCase(p.modelTier()) ? "超级会员" : "普通会员",
                    "exportMaxEdge", p.exportMaxEdge(), "tag", p.tag(),
                    "id", p.code(), "name", p.name(), "type", p.type() == 1 ? "订阅" : "计次",
                    "price", p.price(), "origin", p.originPrice(), "duration", duration, "grant", grant,
                    "status", p.status() == 1, "effectAt", format(p.effectiveAt()),
                    "sellCount", planOrders.size(), "recommend", p.recommend() == 1,
                    "upgrade", p.upgradePolicy(), "benefits", benefits(p.benefitsJson())
            );
        }).toList();

        List<Map<String, Object>> salesCounts = plans.stream().map(p -> {
            long count = orders.stream()
                    .filter(o -> Objects.equals(o.planCode(), p.code()) && PAID_EVER.contains(o.status()))
                    .count();
            BigDecimal amount = orders.stream()
                    .filter(o -> Objects.equals(o.planCode(), p.code()) && PAID_EVER.contains(o.status()))
                    .map(OrderRow::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
            return map("name", p.name(), "count", count, "amount", amount);
        }).toList();

        BigDecimal totalSales = salesCounts.stream()
                .map(m -> (BigDecimal) m.get("amount")).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal conversion = users.isEmpty() ? BigDecimal.ZERO
                : BigDecimal.valueOf(memberCount * 100.0 / users.size()).setScale(1, RoundingMode.HALF_UP);
        BigDecimal arpu = memberCount == 0 ? BigDecimal.ZERO
                : totalSales.divide(BigDecimal.valueOf(memberCount), 1, RoundingMode.HALF_UP);

        Map<String, Object> planSales = map(
                "names", salesCounts.stream().map(m -> m.get("name")).toList(),
                "amounts", salesCounts.stream().map(m -> m.get("amount")).toList(),
                "counts", salesCounts.stream().map(m -> m.get("count")).toList()
        );
        Map<String, Object> stats = map(
                "userTotal", users.size(), "memberCount", memberCount, "conversion", conversion,
                "totalSales", totalSales, "arpu", arpu
        );
        return map("plans", planRows, "planSales", planSales, "stats", stats);
    }

    public Map<String, Object> memberOrders() {
        List<OrderRow> orders = dao.listOrders();
        List<DailyStatRow> stats = last14Stats();
        List<PlanRow> lookupPlans = dao.listPlans();

        List<Map<String, Object>> rows = orders.stream().map(o -> map(
                "id", o.orderNo(), "user", o.userMasked(), "plan", o.planName(),
                "amount", o.amount(), "discount", o.discountAmount(), "channel", channelLabel(o.channel()),
                "status", orderStatusLabel(o.status()), "tradeNo", firstNonBlank(o.tradeNo(), "—"),
                "created", format(o.createdAt()), "abnormal", o.abnormal() == 1,
                "delivered", o.status() == 2 || o.status() == 4 || o.status() == 5
        )).toList();

        Map<LocalDate, BigDecimal> gmvByDay = new LinkedHashMap<>();
        Map<LocalDate, Long> countByDay = new LinkedHashMap<>();
        for (DailyStatRow s : stats) {
            gmvByDay.put(s.statDate(), BigDecimal.ZERO);
            countByDay.put(s.statDate(), 0L);
        }
        for (OrderRow o : orders) {
            if (o.createdAt() == null || !PAID_EVER.contains(o.status())) continue;
            LocalDate day = o.createdAt().toLocalDate();
            if (!gmvByDay.containsKey(day)) continue;
            gmvByDay.computeIfPresent(day, (k, v) -> v.add(o.amount()));
            countByDay.computeIfPresent(day, (k, v) -> v + 1);
        }
        Map<String, Object> trend = map(
                "days", stats.stream().map(s -> s.statDate().format(SHORT_DATE)).toList(),
                "gmv", stats.stream().map(s -> gmvByDay.getOrDefault(s.statDate(), BigDecimal.ZERO)).toList(),
                "orders", stats.stream().map(s -> countByDay.getOrDefault(s.statDate(), 0L)).toList()
        );

        long paid = orders.stream().filter(o -> PAID_EVER.contains(o.status())).count();
        Map<String, Long> channelCounts = orders.stream().filter(o -> PAID_EVER.contains(o.status()))
                .collect(Collectors.groupingBy(o -> channelLabel(o.channel()), LinkedHashMap::new, Collectors.counting()));
        List<Map<String, Object>> channelDist = channelCounts.entrySet().stream()
                .map(e -> map("name", e.getKey(),
                        "value", paid == 0 ? 0 : round1(e.getValue() * 100.0 / paid)))
                .toList();

        List<Map<String, Object>> reconciliation = stats.stream().skip(Math.max(0, stats.size() - 7))
                .map(s -> {
                    BigDecimal platform = gmvByDay.getOrDefault(s.statDate(), BigDecimal.ZERO);
                    return map("day", s.statDate().format(DATE), "platform", platform,
                            "channel", platform, "diff", BigDecimal.ZERO,
                            "note", "管理端仅能核对平台侧金额");
                }).toList();

        LocalDate today = LocalDate.now();
        List<OrderRow> todayOrders = orders.stream().filter(o -> o.createdAt() != null
                && o.createdAt().toLocalDate().equals(today)).toList();
        long todayPaid = todayOrders.stream().filter(o -> o.status() == 2).count();
        BigDecimal todayGmv = todayOrders.stream().filter(o -> PAID_EVER.contains(o.status()))
                .map(OrderRow::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, Object> todayStats = map(
                "orders", todayOrders.size(), "paidOrders", todayPaid, "gmv", todayGmv,
                "genTotal", stats.get(stats.size() - 1).cloudTaskCount(),
                "cloudShare", 100.0
        );

        List<Map<String, Object>> plans = lookupPlans.stream().map(p -> map(
                "id", p.code(), "name", p.name(),
                "grant", p.type() == 1 ? p.durationDays() + " 天" : p.quotaGain() + " 张"
        )).toList();

        return map("orders", rows, "orderTrend", trend, "channelDist", channelDist,
                "reconciliation", reconciliation, "todayStats", todayStats, "plans", plans);
    }

    public Map<String, Object> memberRefunds() {
        List<RefundRow> refunds = dao.listRefunds();
        List<OrderRow> orders = dao.listOrders();
        Map<String, OrderRow> orderByNo = orders.stream()
                .collect(Collectors.toMap(OrderRow::orderNo, Function.identity(), (a, b) -> a));

        List<Map<String, Object>> rows = refunds.stream()
                .map(r -> refundView(r, orderByNo.get(r.orderNo()))).toList();

        List<DailyStatRow> stats = last14Stats();
        Map<String, Object> trend = map(
                "days", stats.stream().map(s -> s.statDate().format(SHORT_DATE)).toList(),
                "amount", stats.stream().map(DailyStatRow::refundAmount).toList(),
                "rate", stats.stream().map(s -> round2(s.orderAmount().compareTo(BigDecimal.ZERO) == 0
                        ? 0 : Math.min(100, s.refundAmount().doubleValue() * 100 / s.orderAmount().doubleValue()))).toList()
        );

        Map<String, Long> reasons = refunds.stream().collect(Collectors.groupingBy(
                r -> refundReasonGroup(r.reasonCode()), LinkedHashMap::new, Collectors.counting()));
        List<Map<String, Object>> reasonRows = reasons.entrySet().stream()
                .map(e -> map("name", e.getKey(), "value", e.getValue())).toList();

        return map("refunds", rows, "refundTrend", trend, "refundReasons", reasonRows,
                "refundTotal30d", refunds.size());
    }

    public Map<String, Object> cloudTasks() {
        List<CloudTaskRow> tasks = dao.listCloudTasks();
        List<DailyStatRow> stats = last14Stats();

        List<Map<String, Object>> rows = tasks.stream().map(t -> map(
                "id", t.taskNo(), "user", t.userMasked(), "type", capabilityLabel(t.capability()),
                "status", statusLabel(t.status()), "cost", t.costMs() == null ? 0 : round1(t.costMs() / 1000.0),
                "retry", t.retryCount(), "hash", shortHash(t.inputFingerprint()),
                "upload", t.inputDeleted() == 1 ? "已删除" : (t.status() <= 1 ? "使用中" : "待清理"),
                "created", format(t.createdAt()),
                "failReason", t.status() == 3 ? firstNonBlank(t.errorMessage(), t.errorCode(), "未知错误") : ""
        )).toList();

        LocalDate today = LocalDate.now();
        List<CloudTaskRow> todayTasks = tasks.stream()
                .filter(t -> t.createdAt() != null && t.createdAt().toLocalDate().equals(today)).toList();
        long running = tasks.stream().filter(t -> t.status() == 0 || t.status() == 1).count();
        double avgCost = tasks.stream().filter(t -> t.costMs() != null && t.costMs() > 0)
                .mapToInt(CloudTaskRow::costMs).average().orElse(0) / 1000.0;
        long deleted = tasks.stream().filter(t -> t.inputDeleted() == 1).count();
        Map<String, Object> cloudStats = map(
                "todayTotal", todayTasks.size(), "running", running, "avgCost", round1(avgCost),
                "fileDeleted", deleted
        );

        Map<LocalDate, Double> costByDay = new LinkedHashMap<>();
        Map<LocalDate, Long> countByDay = new LinkedHashMap<>();
        for (DailyStatRow s : stats) {
            costByDay.put(s.statDate(), 0.0);
            countByDay.put(s.statDate(), 0L);
        }
        Map<LocalDate, List<CloudTaskRow>> tasksByDay = tasks.stream()
                .filter(t -> t.createdAt() != null).collect(Collectors.groupingBy(t -> t.createdAt().toLocalDate()));
        for (Map.Entry<LocalDate, List<CloudTaskRow>> e : tasksByDay.entrySet()) {
            if (!costByDay.containsKey(e.getKey())) continue;
            countByDay.put(e.getKey(), (long) e.getValue().size());
            costByDay.put(e.getKey(), round1(e.getValue().stream().filter(t -> t.costMs() != null)
                    .mapToInt(CloudTaskRow::costMs).average().orElse(0) / 1000.0));
        }
        Map<String, Object> trend = map(
                "days", stats.stream().map(s -> s.statDate().format(SHORT_DATE)).toList(),
                "upload", stats.stream().map(s -> countByDay.getOrDefault(s.statDate(), 0L)).toList(),
                "cost", stats.stream().map(s -> costByDay.getOrDefault(s.statDate(), 0.0)).toList()
        );

        Map<String, Long> types = tasks.stream().collect(Collectors.groupingBy(
                t -> capabilityLabel(t.capability()), LinkedHashMap::new, Collectors.counting()));
        List<Map<String, Object>> typeDist = types.entrySet().stream()
                .map(e -> map("name", e.getKey(), "value", e.getValue())).toList();

        return map("cloudTasks", rows, "cloudStats", cloudStats, "cloudTrend", trend, "typeDist", typeDist);
    }

    public Map<String, Object> serviceLedger() {
        List<QuotaFlowRow> flows = dao.listQuotaFlows();
        List<OrderRow> orders = dao.listOrders();
        List<DailyStatRow> stats = last14Stats();

        List<Map<String, Object>> rows = flows.stream().map(f -> map(
                "id", f.bizNo(), "order", firstNonBlank(f.orderNo(), "—"),
                "type", quotaChangeLabel(f.changeType()), "status", "成功",
                "time", format(f.createdAt()), "operator", f.operator(),
                "amount", signedDelta(f.delta()) + " 次", "remark", f.remark()
        )).toList();

        Map<String, Long> statusGroups = new LinkedHashMap<>();
        statusGroups.put("已支付 + 已入账", 0L);
        statusGroups.put("支付中", 0L);
        statusGroups.put("待支付 / 已关闭", 0L);
        statusGroups.put("退款中", 0L);
        statusGroups.put("已退款", 0L);
        for (OrderRow o : orders) {
            String group = switch (o.status()) {
                case 1 -> "支付中";
                case 2 -> "已支付 + 已入账";
                case 3, 0 -> "待支付 / 已关闭";
                case 4 -> "退款中";
                case 5 -> "已退款";
                default -> "待支付 / 已关闭";
            };
            statusGroups.computeIfPresent(group, (k, v) -> v + 1);
        }
        List<Map<String, Object>> stateDist = statusGroups.entrySet().stream()
                .map(e -> map("name", e.getKey(), "value", e.getValue())).toList();

        Map<LocalDate, Long> grantByDay = new LinkedHashMap<>();
        Map<LocalDate, Long> recycleByDay = new LinkedHashMap<>();
        for (DailyStatRow s : stats) {
            grantByDay.put(s.statDate(), 0L);
            recycleByDay.put(s.statDate(), 0L);
        }
        for (QuotaFlowRow f : flows) {
            if (f.createdAt() == null) continue;
            LocalDate day = f.createdAt().toLocalDate();
            if (!grantByDay.containsKey(day)) continue;
            if (f.delta() > 0) grantByDay.computeIfPresent(day, (k, v) -> v + 1);
            else if (f.delta() < 0) recycleByDay.computeIfPresent(day, (k, v) -> v + 1);
        }
        Map<String, Object> grantTrend = map(
                "days", stats.stream().map(s -> s.statDate().format(SHORT_DATE)).toList(),
                "grants", stats.stream().map(s -> grantByDay.getOrDefault(s.statDate(), 0L)).toList(),
                "recycles", stats.stream().map(s -> recycleByDay.getOrDefault(s.statDate(), 0L)).toList()
        );

        return map("ledgerFlows", rows, "stateDist", stateDist, "grantTrend", grantTrend);
    }

    public Map<String, Object> notifications() {
        List<RefundRow> refunds = dao.listRefunds();
        List<CloudTaskRow> tasks = dao.listCloudTasks();
        List<TemplateRow> templates = dao.listTemplates();

        List<RefundRow> pending = refunds.stream().filter(r -> r.status() == 1 || r.status() == 2).toList();
        RefundRow oldest = pending.stream().min(Comparator.comparing(RefundRow::createdAt)).orElse(null);
        long failed = tasks.stream().filter(t -> t.status() == 3).count();
        List<TemplateRow> risky = templates.stream()
                .filter(t -> t.copyrightSource().contains("待补充")).toList();

        List<Map<String, Object>> list = new ArrayList<>();
        list.add(pending.isEmpty()
                ? notification(1, 0, "退款复核已清空", "暂无待处理的退款单", "mute", "/member/refunds")
                : notification(1, pending.size(), pending.size() + " 笔退款待处理",
                        oldest == null ? "请及时处理" : "最早一笔 " + oldest.refundNo() + " 于 "
                                + (oldest.createdAt() == null ? "—" : oldest.createdAt().format(DATE_TIME).substring(11)) + " 提交",
                        "accent", "/member/refunds"));
        list.add(failed == 0
                ? notification(2, 0, "云任务无失败记录", "全部任务执行正常", "mute", "/cloud-tasks")
                : notification(2, failed, "云任务失败 " + failed + " 条", "可手动重试或删除", "warm", "/cloud-tasks"));
        list.add(risky.isEmpty()
                ? notification(3, 0, "版权来源登记齐全", "无需处理", "mute", "/templates")
                : notification(3, risky.size(), "版权来源待补充",
                        risky.stream().map(TemplateRow::code).collect(Collectors.joining("、")), "primary", "/templates"));

        return map("notifications", list,
                "pending", list.stream().mapToLong(n -> ((Number) n.get("count")).longValue()).sum());
    }

    private Map<String, Object> refundView(RefundRow r, OrderRow order) {
        boolean usedBenefit = r.usedBenefit() == 1;
        boolean secondReview = r.amount().compareTo(BigDecimal.valueOf(100)) >= 0 || usedBenefit;
        String status;
        int step;
        Integer rejectedAt = null;
        List<Integer> skipped = new ArrayList<>();
        List<Map<String, Object>> flow = new ArrayList<>();
        String applyAt = format(r.createdAt());

        flow.add(flowItem(1, "申请提交", applyAt + " · 用户端"));
        switch (r.status()) {
            case 1 -> {
                status = "待初审";
                step = 1;
            }
            case 2 -> {
                if (secondReview) {
                    status = "待复核";
                    step = 2;
                    flow.add(flowItem(2, "客服初审", format(r.auditAt()) + " · " + r.auditName()
                            + (usedBenefit ? " · 权益已使用，转主管复核" : " · 金额 ≥ 100 元，转主管复核")));
                } else {
                    status = "已打款";
                    step = 4;
                    skipped.add(3);
                    flow.add(flowItem(2, "客服初审", format(r.auditAt()) + " · " + r.auditName() + " · 初审通过"));
                    flow.add(flowItem(4, "财务打款", format(r.auditAt()) + " · 系统 · 已提交原路退回"));
                    if (r.quotaRecycled() > 0) {
                        step = 5;
                        flow.add(flowItem(5, "权益回收", format(r.auditAt()) + " · 已回收 " + r.quotaRecycled() + " 次"));
                    }
                }
            }
            case 3 -> {
                status = "已驳回";
                step = 1;
                rejectedAt = 2;
                flow.add(flowItem(2, "驳回", format(r.auditAt()) + " · " + r.auditName()
                        + " · " + firstNonBlank(r.rejectReason(), "不符合退款条件")));
            }
            case 4 -> {
                status = "已打款";
                step = 4;
                if (secondReview) {
                    flow.add(flowItem(2, "客服初审", format(r.auditAt()) + " · " + r.auditName() + " · 初审通过"));
                    flow.add(flowItem(3, "主管复核", format(r.auditAt()) + " · " + r.auditName() + " · 复核通过"));
                } else {
                    skipped.add(3);
                    flow.add(flowItem(2, "客服初审", format(r.auditAt()) + " · " + r.auditName() + " · 初审通过"));
                }
                flow.add(flowItem(4, "财务打款", format(r.auditAt()) + " · 系统 · 已原路退回"));
                if (r.quotaRecycled() > 0) {
                    step = 5;
                    flow.add(flowItem(5, "权益回收", format(r.auditAt()) + " · 已回收 " + r.quotaRecycled() + " 次"));
                }
            }
            default -> {
                status = "待初审";
                step = 1;
            }
        }

        Map<String, Object> view = map(
                "id", r.refundNo(), "order", r.orderNo(), "user", r.userMasked(), "plan", r.planName(),
                "amount", r.amount(), "usedBenefit", usedBenefit,
                "reason", firstNonBlank(r.reasonText(), r.reasonCode()), "status", status,
                "applyAt", applyAt, "channel", order == null ? "—" : channelLabel(order.channel()),
                "step", step, "operator", r.auditName(), "flow", flow, "skipped", skipped
        );
        if (rejectedAt != null) view.put("rejectedAt", rejectedAt);
        return view;
    }

    /**
     * 近 14 天统一口径：全部从明细表实时聚合，避免看板与明细页出现两个“今日”数字。
     * app_daily_stat 仅保留为历史归档表，不再作为前端页面数据源。
     */
    private List<DailyStatRow> last14Stats() {
        List<UserRow> users = dao.listUsers();
        List<CloudTaskRow> tasks = dao.listCloudTasks();
        List<OrderRow> orders = dao.listOrders();
        List<RefundRow> refunds = dao.listRefunds();

        Map<LocalDate, Long> usersByDay = users.stream()
                .filter(u -> u.registerAt() != null)
                .collect(Collectors.groupingBy(u -> u.registerAt().toLocalDate(), Collectors.counting()));
        Map<LocalDate, List<CloudTaskRow>> tasksByDay = tasks.stream()
                .filter(t -> t.createdAt() != null)
                .collect(Collectors.groupingBy(t -> t.createdAt().toLocalDate()));

        Map<LocalDate, BigDecimal> revenueByDay = new LinkedHashMap<>();
        for (OrderRow order : orders) {
            if (order.paidAt() == null || !PAID_EVER.contains(order.status())) continue;
            revenueByDay.merge(order.paidAt().toLocalDate(), order.amount(), BigDecimal::add);
        }

        Map<LocalDate, BigDecimal> refundByDay = new LinkedHashMap<>();
        for (RefundRow refund : refunds) {
            if (refund.createdAt() == null || refund.status() != 4) continue;
            refundByDay.merge(refund.createdAt().toLocalDate(), refund.amount(), BigDecimal::add);
        }

        List<DailyStatRow> filled = new ArrayList<>();
        LocalDate today = LocalDate.now();
        for (int i = 13; i >= 0; i--) {
            LocalDate day = today.minusDays(i);
            List<CloudTaskRow> dayTasks = tasksByDay.getOrDefault(day, List.of());
            int taskCount = dayTasks.size();
            int successCount = (int) dayTasks.stream().filter(t -> t.status() == 2).count();
            int failCount = (int) dayTasks.stream().filter(t -> t.status() == 3).count();
            int deletedCount = (int) dayTasks.stream().filter(t -> t.inputDeleted() == 1).count();
            filled.add(new DailyStatRow(day,
                    usersByDay.getOrDefault(day, 0L).intValue(), taskCount, successCount, failCount,
                    taskCount, deletedCount,
                    revenueByDay.getOrDefault(day, BigDecimal.ZERO),
                    refundByDay.getOrDefault(day, BigDecimal.ZERO)));
        }
        return filled;
    }

    private List<String> benefits(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return List.of(objectMapper.readValue(json, String[].class));
        } catch (Exception e) {
            return List.of();
        }
    }

    private static Map<String, Object> kpi(String key, String label, Object value, String unit, String icon,
                                           String tone, Number delta, String hint) {
        return kpi(key, label, value, unit, icon, tone, delta, hint, false, false);
    }

    private static Map<String, Object> kpi(String key, String label, Object value, String unit, String icon,
                                           String tone, Number delta, String hint, boolean digits) {
        return kpi(key, label, value, unit, icon, tone, delta, hint, digits, false);
    }

    private static Map<String, Object> kpi(String key, String label, Object value, String unit, String icon,
                                           String tone, Number delta, String hint, boolean digits, boolean invert) {
        Map<String, Object> item = map(
                "key", key, "label", label, "value", value, "unit", unit, "icon", icon, "tone", tone,
                "delta", delta, "hint", hint, "invert", invert
        );
        if (digits) item.put("digits", 1);
        return item;
    }

    private static Map<String, Object> todo(int id, String level, String text, String path, String time) {
        return map("id", id, "level", level, "text", text, "path", path, "time", time);
    }

    private static Map<String, Object> notification(int id, long count, String title, String desc,
                                                    String type, String path) {
        return map("id", id, "count", count, "title", title, "desc", desc, "time", "实时",
                "type", type, "path", path);
    }

    private static Map<String, Object> flowItem(int stage, String title, String detail) {
        return map("stage", stage, "title", title, "detail", detail);
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return map;
    }

    private static List<String> splitTags(String tags) {
        if (tags == null || tags.isBlank()) return List.of();
        return List.of(tags.split("[,，]"));
    }

    private static String format(LocalDateTime value) {
        return value == null ? "—" : value.format(DATE_TIME);
    }

    private static String relative(LocalDateTime value) {
        if (value == null) return "—";
        LocalDate day = value.toLocalDate();
        String time = value.format(DateTimeFormatter.ofPattern("HH:mm"));
        if (day.equals(LocalDate.now())) return "今天 " + time;
        if (day.equals(LocalDate.now().minusDays(1))) return "昨天 " + time;
        long days = ChronoUnit.DAYS.between(day, LocalDate.now());
        if (days < 30) return day.format(SHORT_DATE) + " " + time;
        return day.format(DATE);
    }

    private static String publicUserId(long id) {
        return "U-" + id;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value;
        }
        return "—";
    }

    private static double rate(int success, int total) {
        return total <= 0 ? 0 : success * 100.0 / total;
    }

    private static double round1(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private static double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private static double delta(double current, double previous) {
        if (previous == 0) return current == 0 ? 0 : 100;
        return round1((current - previous) * 100 / previous);
    }

    private static String signedDelta(int delta) {
        return (delta > 0 ? "+" : "") + delta;
    }

    private static String percentHead(BigDecimal ratio) {
        if (ratio == null) return "—";
        BigDecimal percent = ratio.multiply(BigDecimal.valueOf(100)).stripTrailingZeros();
        return percent.toPlainString() + "%";
    }

    private static String shortHash(String hash) {
        if (hash == null || hash.isBlank()) return "—";
        return hash.length() <= 12 ? hash : hash.substring(0, 6) + "…" + hash.substring(hash.length() - 4);
    }

    private static String channelLabel(String channel) {
        if (channel == null) return "—";
        return switch (channel.toUpperCase(Locale.ROOT)) {
            case "WECHAT" -> "微信支付";
            case "ALIPAY" -> "支付宝";
            case "APPLE" -> "Apple 内购";
            default -> channel;
        };
    }

    private static String orderStatusLabel(int status) {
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

    private static String capabilityLabel(String capability) {
        if (capability == null) return "其他";
        return switch (capability) {
            case "SUPER_RESOLUTION" -> "超分增强";
            case "GEN_BACKGROUND" -> "背景替换";
            case "MODEL_STYLE" -> "风格化";
            case "PLANNER" -> "智能编排";
            case "MATTING" -> "人像分割";
            case "DEPTH" -> "深度估计";
            case "FACE_DETECT" -> "人脸检测";
            case "FILTER" -> "滤镜 LUT";
            default -> capability;
        };
    }

    private static String statusLabel(int status) {
        return switch (status) {
            case 0 -> "排队中";
            case 1 -> "处理中";
            case 2 -> "成功";
            case 3 -> "失败";
            case 4 -> "已取消";
            default -> "未知";
        };
    }

    private static String quotaChangeLabel(int type) {
        return switch (type) {
            case 1 -> "注册赠送";
            case 2 -> "生成扣减";
            case 3 -> "失败回滚";
            case 4 -> "人工调整";
            case 5 -> "活动赠送";
            case 6 -> "退款回退";
            case 7 -> "会员发放";
            default -> "额度变更";
        };
    }

    private static String agreementLabel(String code) {
        return switch (code) {
            case "PORTRAIT" -> "肖像权授权";
            case "PRIVACY" -> "隐私政策";
            case "SERVICE" -> "用户服务协议";
            default -> code;
        };
    }

    private static String refundReasonGroup(String code) {
        if (code == null) return "其他";
        return switch (code) {
            case "重复购买", "重复扣款", "误购", "误操作" -> "误购 / 重复购买";
            case "效果不符", "功能不符" -> "效果与预览不符";
            case "生成失败" -> "生成失败未补偿";
            default -> "其他";
        };
    }

    private static long countRefundsBeforeToday(List<RefundRow> refunds) {
        LocalDate today = LocalDate.now();
        return refunds.stream().filter(r -> (r.status() == 1 || r.status() == 2)
                && r.createdAt() != null && r.createdAt().toLocalDate().isBefore(today)).count();
    }

}

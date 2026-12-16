package com.photoshot.demo.admin.read;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理后台只读数据访问（F-ADM-01~07 / F-SRV-04/05）。
 *
 * 课程设计数据量很小，这里一次性读取明细，由 Service 在 Java 侧聚合。
 * 这样 SQL 少、口径集中，页面上的 KPI、曲线和列表都来自同一批行，不会互相打架。
 */
@Repository
@RequiredArgsConstructor
public class AdminReadDao {

    private final JdbcTemplate jdbc;

    public record TemplateRow(String code, String name, String category, String sceneDesc, String tags,
                              String bundleVersion, BigDecimal sizeMb, String previewKey, String previewUrl,
                              int sortNo, int status,
                              String copyrightSource, String specText, String assetDesc, int supportBlur,
                              int supportStylize, int coverTone, int referencedCount, LocalDateTime updatedAt) {
    }

    public record IdSpecRow(String code, String name, String sizeMm, String sizePx, BigDecimal headRatio,
                            String usageTags, int formal, int status) {
    }

    public record StickerPackRow(String code, String name, int stickerCount, BigDecimal sizeMb, int status,
                                 LocalDateTime updatedAt) {
    }

    public record StickerItemRow(String code, String name, String objectKey, String imageUrl, int sortNo,
                                 int status, LocalDateTime updatedAt) {
    }

    public record ModelPackageRow(String code, String name, String capability, String version, BigDecimal sizeMb,
                                  int bundleInApp, int grayPercent, int status, LocalDateTime updatedAt) {
    }

    public record UserRow(long id, String phoneMasked, String emailMasked, String nickname, int status,
                          LocalDateTime registerAt, LocalDateTime lastLoginAt, int balance, int orderCount,
                          int taskCount) {
    }

    public record MembershipRow(long userId, String planCode, String planName, LocalDateTime expireAt) {
    }

    public record MembershipDetailRow(long userId, String planCode, String planName, LocalDateTime effectiveAt,
                                   LocalDateTime expireAt) {
    }

    public record ConsentRow(long userId, String agreementCode, int status, LocalDateTime signedAt) {
    }

    public record PlanRow(String code, String name, int type, BigDecimal price, BigDecimal originPrice,
                          int durationDays, int quotaGain, String modelTier, int exportMaxEdge, String benefitsJson,
                          String upgradePolicy, String tag, int recommend, int status, LocalDateTime effectiveAt) {
    }

    public record OrderRow(long id, String orderNo, long userId, String planCode, String planName, BigDecimal amount,
                           BigDecimal discountAmount, int status, String channel, String tradeNo, LocalDateTime paidAt,
                           LocalDateTime createdAt, int refundStatus, int abnormal, int quotaGain, String userMasked) {
    }

    public record RefundRow(long id, String refundNo, String orderNo, long userId, BigDecimal amount,
                            String reasonCode, String reasonText, int status, String rejectReason, int usedBenefit,
                            int quotaRecycled, String auditName, LocalDateTime auditAt, LocalDateTime createdAt,
                            String userMasked, String planName, int orderStatus) {
    }

    public record CloudTaskRow(long id, String taskNo, long userId, String capability, String modelTier, int status,
                               String inputFingerprint, int inputDeleted, LocalDateTime resultReturnedAt,
                               LocalDateTime resultAckAt, String errorCode, String errorMessage, int retryCount,
                               Integer costMs, LocalDateTime createdAt, String userMasked) {
    }

    public record QuotaFlowRow(long id, String bizNo, long userId, int changeType, int delta, int balanceAfter,
                               String taskNo, String orderNo, String operator, String remark, LocalDateTime createdAt) {
    }

    public record DailyStatRow(java.time.LocalDate statDate, int newUserCount, int cloudTaskCount,
                               int cloudSuccessCnt, int cloudFailCnt, int upCount, int deletionCount,
                               BigDecimal orderAmount, BigDecimal refundAmount) {
    }

    public List<TemplateRow> listTemplates() {
        return jdbc.query("SELECT t.template_code, t.template_name, t.category, t.scene_desc, t.tags, "
                        + "t.bundle_version, t.bundle_size_mb, t.preview_key, "
                        + "COALESCE(o.file_url, '') AS preview_url, t.sort_no, t.status, "
                        + "t.copyright_source, t.spec_text, t.asset_desc, t.support_blur, t.support_stylize, "
                        + "t.cover_tone, t.referenced_count, t.updated_at "
                        + "FROM app_studio_template t "
                        + "LEFT JOIN app_oss_object o ON o.id = (SELECT MAX(o2.id) FROM app_oss_object o2 "
                        + "WHERE o2.object_key = t.preview_key) "
                        + "ORDER BY t.sort_no, t.id",
                (rs, rowNum) -> new TemplateRow(
                        rs.getString("template_code"), rs.getString("template_name"), rs.getString("category"),
                        rs.getString("scene_desc"), rs.getString("tags"), rs.getString("bundle_version"),
                        rs.getBigDecimal("bundle_size_mb"), rs.getString("preview_key"),
                        rs.getString("preview_url"), rs.getInt("sort_no"),
                        rs.getInt("status"), rs.getString("copyright_source"), rs.getString("spec_text"),
                        rs.getString("asset_desc"), rs.getInt("support_blur"), rs.getInt("support_stylize"),
                        rs.getInt("cover_tone"), rs.getInt("referenced_count"), time(rs, "updated_at")));
    }

    public List<IdSpecRow> listIdSpecs() {
        return jdbc.query("SELECT spec_code, spec_name, size_mm, size_px, head_ratio, usage_tags, formal, status "
                        + "FROM app_id_spec ORDER BY sort_no, id",
                (rs, rowNum) -> new IdSpecRow(rs.getString("spec_code"), rs.getString("spec_name"),
                        rs.getString("size_mm"), rs.getString("size_px"), rs.getBigDecimal("head_ratio"),
                        rs.getString("usage_tags"), rs.getInt("formal"), rs.getInt("status")));
    }

    public List<StickerPackRow> listStickerPacks() {
        return jdbc.query("SELECT pack_code, pack_name, sticker_count, size_mb, status, updated_at "
                        + "FROM app_sticker_pack ORDER BY pack_code",
                (rs, rowNum) -> new StickerPackRow(rs.getString("pack_code"), rs.getString("pack_name"),
                        rs.getInt("sticker_count"), rs.getBigDecimal("size_mb"), rs.getInt("status"),
                        time(rs, "updated_at")));
    }

    public List<StickerItemRow> listStickerItems() {
        return jdbc.query("SELECT s.sticker_code, s.sticker_name, s.object_key, "
                        + "COALESCE(o.file_url, s.image_url) AS image_url, s.sort_no, s.status, s.updated_at "
                        + "FROM app_sticker_item s "
                        + "LEFT JOIN app_oss_object o ON o.id = (SELECT MAX(o2.id) FROM app_oss_object o2 "
                        + "WHERE o2.object_key = s.object_key) "
                        + "ORDER BY s.sort_no, s.id",
                (rs, rowNum) -> new StickerItemRow(rs.getString("sticker_code"), rs.getString("sticker_name"),
                        rs.getString("object_key"), rs.getString("image_url"), rs.getInt("sort_no"),
                        rs.getInt("status"), time(rs, "updated_at")));
    }

    public List<ModelPackageRow> listModelPackages() {
        return jdbc.query("SELECT package_code, package_name, capability, version, size_mb, bundle_in_app, "
                        + "gray_percent, status, updated_at FROM app_model_package ORDER BY package_code, version",
                (rs, rowNum) -> new ModelPackageRow(rs.getString("package_code"), rs.getString("package_name"),
                        rs.getString("capability"), rs.getString("version"), rs.getBigDecimal("size_mb"),
                        rs.getInt("bundle_in_app"), rs.getInt("gray_percent"), rs.getInt("status"),
                        time(rs, "updated_at")));
    }

    public List<UserRow> listUsers() {
        return jdbc.query("SELECT u.id, u.phone_masked, u.email_masked, u.nickname, u.status, u.register_at, "
                        + "u.last_login_at, COALESCE(q.balance, 0) AS balance, "
                        + "COALESCE(o.cnt, 0) AS order_count, COALESCE(t.cnt, 0) AS task_count "
                        + "FROM app_user u "
                        + "LEFT JOIN app_quota_account q ON q.user_id = u.id "
                        + "LEFT JOIN (SELECT user_id, COUNT(*) AS cnt FROM app_order GROUP BY user_id) o ON o.user_id = u.id "
                        + "LEFT JOIN (SELECT user_id, COUNT(*) AS cnt FROM app_cloud_task GROUP BY user_id) t ON t.user_id = u.id "
                        + "ORDER BY u.register_at DESC, u.id DESC",
                (rs, rowNum) -> new UserRow(rs.getLong("id"), rs.getString("phone_masked"),
                        rs.getString("email_masked"), rs.getString("nickname"), rs.getInt("status"),
                        time(rs, "register_at"), time(rs, "last_login_at"), rs.getInt("balance"),
                        rs.getInt("order_count"), rs.getInt("task_count")));
    }

    public List<MembershipRow> listActiveMemberships() {
        return jdbc.query("SELECT m.user_id, m.plan_code, p.plan_name, m.expire_at "
                        + "FROM app_user_member m JOIN app_member_plan p ON p.plan_code = m.plan_code "
                        + "WHERE m.status = 1 AND (m.expire_at IS NULL OR m.expire_at > NOW()) "
                        + "ORDER BY m.expire_at DESC",
                (rs, rowNum) -> new MembershipRow(rs.getLong("user_id"), rs.getString("plan_code"),
                        rs.getString("plan_name"), time(rs, "expire_at")));
    }

    public List<MembershipDetailRow> listMemberships() {
        return jdbc.query("SELECT m.user_id, m.plan_code, p.plan_name, m.effective_at, m.expire_at "
                        + "FROM app_user_member m JOIN app_member_plan p ON p.plan_code = m.plan_code "
                        + "ORDER BY m.created_at DESC, m.id DESC",
                (rs, rowNum) -> new MembershipDetailRow(rs.getLong("user_id"), rs.getString("plan_code"),
                        rs.getString("plan_name"), time(rs, "effective_at"), time(rs, "expire_at")));
    }

    public List<ConsentRow> listConsents() {
        return jdbc.query("SELECT user_id, agreement_code, status, signed_at FROM app_user_consent "
                        + "ORDER BY signed_at DESC, id DESC",
                (rs, rowNum) -> new ConsentRow(rs.getLong("user_id"), rs.getString("agreement_code"),
                        rs.getInt("status"), time(rs, "signed_at")));
    }

    public List<PlanRow> listPlans() {
        return jdbc.query("SELECT plan_code, plan_name, plan_type, price, origin_price, duration_days, quota_gain, "
                        + "model_tier, export_max_edge, benefits_json, upgrade_policy, tag, recommend, status, "
                        + "effective_at FROM app_member_plan WHERE plan_code IN ('PL-STD', 'PL-HIGH') ORDER BY id",
                (rs, rowNum) -> new PlanRow(rs.getString("plan_code"), rs.getString("plan_name"),
                        rs.getInt("plan_type"), rs.getBigDecimal("price"), rs.getBigDecimal("origin_price"),
                        rs.getInt("duration_days"), rs.getInt("quota_gain"), rs.getString("model_tier"),
                        rs.getInt("export_max_edge"), rs.getString("benefits_json"),
                        rs.getString("upgrade_policy"), rs.getString("tag"), rs.getInt("recommend"),
                        rs.getInt("status"), time(rs, "effective_at")));
    }

    public List<OrderRow> listOrders() {
        return jdbc.query("SELECT o.id, o.order_no, o.user_id, o.plan_code, "
                        + "COALESCE(p.plan_name, JSON_UNQUOTE(JSON_EXTRACT(o.plan_snapshot, '$.name')), o.plan_code) AS plan_name, "
                        + "o.amount, o.discount_amount, o.status, o.channel, o.channel_trade_no, o.paid_at, "
                        + "o.created_at, o.refund_status, o.abnormal, o.quota_gain, "
                        + "COALESCE(u.phone_masked, u.email_masked, CONCAT('U-', u.id)) AS user_masked "
                        + "FROM app_order o "
                        + "LEFT JOIN app_user u ON u.id = o.user_id "
                        + "LEFT JOIN app_member_plan p ON p.plan_code = o.plan_code "
                        + "ORDER BY o.created_at DESC, o.id DESC",
                (rs, rowNum) -> new OrderRow(rs.getLong("id"), rs.getString("order_no"), rs.getLong("user_id"),
                        rs.getString("plan_code"), rs.getString("plan_name"), rs.getBigDecimal("amount"),
                        rs.getBigDecimal("discount_amount"), rs.getInt("status"), rs.getString("channel"),
                        rs.getString("channel_trade_no"), time(rs, "paid_at"), time(rs, "created_at"),
                        rs.getInt("refund_status"), rs.getInt("abnormal"), rs.getInt("quota_gain"),
                        rs.getString("user_masked")));
    }

    public List<RefundRow> listRefunds() {
        return jdbc.query("SELECT r.id, r.refund_no, r.order_no, r.user_id, r.amount, r.reason_code, r.reason_text, "
                        + "r.status, r.reject_reason, r.used_benefit, r.quota_recycled, r.audit_at, r.created_at, "
                        + "COALESCE(a.real_name, a.username, '—') AS audit_name, "
                        + "COALESCE(u.phone_masked, u.email_masked, CONCAT('U-', u.id)) AS user_masked, "
                        + "COALESCE(p.plan_name, o.plan_code, '—') AS plan_name, COALESCE(o.status, 0) AS order_status "
                        + "FROM app_refund r "
                        + "LEFT JOIN app_order o ON o.order_no = r.order_no "
                        + "LEFT JOIN app_user u ON u.id = r.user_id "
                        + "LEFT JOIN app_member_plan p ON p.plan_code = o.plan_code "
                        + "LEFT JOIN sys_admin a ON a.id = r.audit_admin_id "
                        + "ORDER BY r.created_at DESC, r.id DESC",
                (rs, rowNum) -> new RefundRow(rs.getLong("id"), rs.getString("refund_no"), rs.getString("order_no"),
                        rs.getLong("user_id"), rs.getBigDecimal("amount"), rs.getString("reason_code"),
                        rs.getString("reason_text"), rs.getInt("status"), rs.getString("reject_reason"),
                        rs.getInt("used_benefit"), rs.getInt("quota_recycled"), rs.getString("audit_name"),
                        time(rs, "audit_at"), time(rs, "created_at"), rs.getString("user_masked"),
                        rs.getString("plan_name"), rs.getInt("order_status")));
    }

    public List<CloudTaskRow> listCloudTasks() {
        return jdbc.query("SELECT t.id, t.task_no, t.user_id, t.capability, t.model_tier, t.status, "
                        + "t.input_fingerprint, t.input_deleted, t.result_returned_at, t.result_ack_at, "
                        + "t.error_code, t.error_message, t.retry_count, t.cost_ms, t.created_at, "
                        + "COALESCE(u.phone_masked, u.email_masked, CONCAT('U-', u.id)) AS user_masked "
                        + "FROM app_cloud_task t LEFT JOIN app_user u ON u.id = t.user_id "
                        + "ORDER BY t.created_at DESC, t.id DESC",
                (rs, rowNum) -> new CloudTaskRow(rs.getLong("id"), rs.getString("task_no"), rs.getLong("user_id"),
                        rs.getString("capability"), rs.getString("model_tier"), rs.getInt("status"),
                        rs.getString("input_fingerprint"), rs.getInt("input_deleted"), time(rs, "result_returned_at"),
                        time(rs, "result_ack_at"), rs.getString("error_code"), rs.getString("error_message"),
                        rs.getInt("retry_count"), nullableInt(rs, "cost_ms"), time(rs, "created_at"),
                        rs.getString("user_masked")));
    }

    public List<QuotaFlowRow> listQuotaFlows() {
        return jdbc.query("SELECT id, biz_no, user_id, change_type, delta, balance_after, task_no, order_no, "
                        + "operator, remark, created_at FROM app_quota_flow ORDER BY created_at DESC, id DESC",
                (rs, rowNum) -> new QuotaFlowRow(rs.getLong("id"), rs.getString("biz_no"), rs.getLong("user_id"),
                        rs.getInt("change_type"), rs.getInt("delta"), rs.getInt("balance_after"),
                        rs.getString("task_no"), rs.getString("order_no"), rs.getString("operator"),
                        rs.getString("remark"), time(rs, "created_at")));
    }

    /** 近 N 天看板汇总；管理端优先读明细，汇总表仅作为历史曲线补位。 */
    public List<DailyStatRow> listDailyStats(int days) {
        return jdbc.query("SELECT stat_date, new_user_count, cloud_task_count, cloud_success_cnt, cloud_fail_cnt, "
                        + "up_count, deletion_count, order_amount, refund_amount FROM app_daily_stat "
                        + "WHERE stat_date >= DATE_SUB(CURDATE(), INTERVAL ? DAY) ORDER BY stat_date",
                (rs, rowNum) -> new DailyStatRow(rs.getDate("stat_date").toLocalDate(),
                        rs.getInt("new_user_count"), rs.getInt("cloud_task_count"), rs.getInt("cloud_success_cnt"),
                        rs.getInt("cloud_fail_cnt"), rs.getInt("up_count"), rs.getInt("deletion_count"),
                        rs.getBigDecimal("order_amount"), rs.getBigDecimal("refund_amount")),
                Math.max(days, 1));
    }

    private static LocalDateTime time(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column) == null ? null : rs.getTimestamp(column).toLocalDateTime();
    }

    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}

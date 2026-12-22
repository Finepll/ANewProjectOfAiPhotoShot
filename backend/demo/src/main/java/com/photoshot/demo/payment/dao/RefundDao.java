package com.photoshot.demo.payment.dao;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 退款与售后（app_refund）。 */
@Repository
@RequiredArgsConstructor
public class RefundDao {

    private final JdbcTemplate jdbc;

    /** 后台审批读取的退款单完整字段。 */
    public record RefundRecord(long id, String refundNo, String orderNo, long userId, BigDecimal amount,
                               String reasonCode, String reasonText, int status, String rejectReason,
                               int usedBenefit, int quotaRecycled, String channelRefundNo,
                               Long auditAdminId, LocalDateTime auditAt, LocalDateTime createdAt,
                               LocalDateTime updatedAt) {
    }

    private static final String COLUMNS = "id, refund_no, order_no, user_id, amount, reason_code, reason_text, "
            + "status, reject_reason, used_benefit, quota_recycled, channel_refund_no, audit_admin_id, "
            + "audit_at, created_at, updated_at";

    private static final RowMapper<RefundRecord> MAPPER = (rs, rowNum) -> new RefundRecord(
            rs.getLong("id"), rs.getString("refund_no"), rs.getString("order_no"), rs.getLong("user_id"),
            rs.getBigDecimal("amount"), rs.getString("reason_code"), rs.getString("reason_text"),
            rs.getInt("status"), rs.getString("reject_reason"), rs.getInt("used_benefit"),
            rs.getInt("quota_recycled"), rs.getString("channel_refund_no"),
            rs.getObject("audit_admin_id") == null ? null : rs.getLong("audit_admin_id"),
            rs.getTimestamp("audit_at") == null ? null : rs.getTimestamp("audit_at").toLocalDateTime(),
            rs.getTimestamp("created_at") == null ? null : rs.getTimestamp("created_at").toLocalDateTime(),
            rs.getTimestamp("updated_at") == null ? null : rs.getTimestamp("updated_at").toLocalDateTime());

    public Optional<RefundRecord> findByNo(String refundNo) {
        List<RefundRecord> list = jdbc.query("SELECT " + COLUMNS + " FROM app_refund WHERE refund_no = ?",
                MAPPER, refundNo);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    /** 初审通过且需要二级复核：1 -> 2。 */
    public int markReview(String refundNo, long adminId, LocalDateTime now) {
        return jdbc.update("UPDATE app_refund SET status = 2, audit_admin_id = ?, audit_at = ?, updated_at = ? "
                        + "WHERE refund_no = ? AND status = 1",
                adminId, now, now, refundNo);
    }

    /** 终审通过：1/2 -> 4，同时记录权益回收与渠道退款号。 */
    public int markApproved(String refundNo, long adminId, int quotaRecycled, int usedBenefit,
                            String channelRefundNo, LocalDateTime now) {
        return jdbc.update("UPDATE app_refund SET status = 4, audit_admin_id = ?, audit_at = ?, "
                        + "reject_reason = NULL, quota_recycled = ?, used_benefit = ?, channel_refund_no = ?, "
                        + "updated_at = ? WHERE refund_no = ? AND status IN (1, 2)",
                adminId, now, quotaRecycled, usedBenefit, channelRefundNo, now, refundNo);
    }

    /** 驳回：1/2 -> 3。 */
    public int markRejected(String refundNo, long adminId, String reason, LocalDateTime now) {
        return jdbc.update("UPDATE app_refund SET status = 3, audit_admin_id = ?, audit_at = ?, "
                        + "reject_reason = ?, updated_at = ? WHERE refund_no = ? AND status IN (1, 2)",
                adminId, now, reason, now, refundNo);
    }

    public void insert(String refundNo, String orderNo, long userId, BigDecimal amount,
                       String reasonCode, String reasonText, int usedBenefit, int quotaRecycled,
                       String channelRefundNo, LocalDateTime now) {
        jdbc.update("INSERT INTO app_refund (refund_no, order_no, user_id, amount, reason_code, "
                        + "reason_text, status, reject_reason, used_benefit, quota_recycled, "
                        + "channel_refund_no, audit_admin_id, audit_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 4, NULL, ?, ?, ?, NULL, ?, ?, ?)",
                refundNo, orderNo, userId, amount, reasonCode, reasonText, usedBenefit,
                quotaRecycled, channelRefundNo, now, now, now);
    }
}

package com.photoshot.demo.payment.dao;

import com.photoshot.demo.payment.entity.PaymentOrder;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 支付订单 DAO（app_order）。 */
@Repository
@RequiredArgsConstructor
public class PaymentOrderDao {

    private static final String COLUMNS = "id, order_no, user_id, plan_code, plan_snapshot, amount, discount_amount, "
            + "status, channel, channel_trade_no, prepay_id, idempotent_key, paid_at, closed_at, expire_at, "
            + "refund_status, quota_gain, created_at, updated_at";

    private static final RowMapper<PaymentOrder> MAPPER = (rs, rowNum) -> {
        PaymentOrder order = new PaymentOrder();
        order.setId(rs.getLong("id"));
        order.setOrderNo(rs.getString("order_no"));
        order.setUserId(rs.getLong("user_id"));
        order.setPlanCode(rs.getString("plan_code"));
        order.setPlanSnapshot(rs.getString("plan_snapshot"));
        order.setAmount(rs.getBigDecimal("amount"));
        order.setDiscountAmount(rs.getBigDecimal("discount_amount"));
        order.setStatus(rs.getInt("status"));
        order.setChannel(rs.getString("channel"));
        order.setChannelTradeNo(rs.getString("channel_trade_no"));
        order.setPrepayId(rs.getString("prepay_id"));
        order.setIdempotentKey(rs.getString("idempotent_key"));
        order.setPaidAt(rs.getTimestamp("paid_at") == null ? null : rs.getTimestamp("paid_at").toLocalDateTime());
        order.setClosedAt(rs.getTimestamp("closed_at") == null ? null : rs.getTimestamp("closed_at").toLocalDateTime());
        order.setExpireAt(rs.getTimestamp("expire_at") == null ? null : rs.getTimestamp("expire_at").toLocalDateTime());
        order.setRefundStatus(rs.getInt("refund_status"));
        order.setQuotaGain(rs.getInt("quota_gain"));
        order.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
        order.setUpdatedAt(rs.getTimestamp("updated_at").toLocalDateTime());
        return order;
    };

    private final JdbcTemplate jdbc;

    public Optional<PaymentOrder> findByOrderNo(String orderNo) {
        List<PaymentOrder> list = jdbc.query("SELECT " + COLUMNS + " FROM app_order WHERE order_no = ?",
                MAPPER, orderNo);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    public Optional<PaymentOrder> findByIdempotentKey(String idempotentKey) {
        List<PaymentOrder> list = jdbc.query("SELECT " + COLUMNS + " FROM app_order WHERE idempotent_key = ?",
                MAPPER, idempotentKey);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    public void insert(PaymentOrder order) {
        jdbc.update("INSERT INTO app_order (order_no, user_id, plan_code, plan_snapshot, amount, discount_amount, "
                        + "status, channel, prepay_id, idempotent_key, expire_at, refund_status, quota_gain, "
                        + "created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?)",
                order.getOrderNo(), order.getUserId(), order.getPlanCode(), order.getPlanSnapshot(),
                order.getAmount(), order.getDiscountAmount() == null ? BigDecimal.ZERO : order.getDiscountAmount(),
                order.getStatus(), order.getChannel(), order.getPrepayId(), order.getIdempotentKey(),
                order.getExpireAt(), order.getQuotaGain(), order.getCreatedAt(), order.getUpdatedAt());
    }

    public void updatePrepayId(String orderNo, String prepayId, int status, LocalDateTime now) {
        jdbc.update("UPDATE app_order SET prepay_id = ?, status = ?, updated_at = ? WHERE order_no = ?",
                prepayId, status, now, orderNo);
    }

    /** 只有待支付 / 支付中的订单可以转为已支付，返回受影响行数用于幂等判断。 */
    public int markPaid(String orderNo, String transactionId, LocalDateTime paidAt) {
        return jdbc.update("UPDATE app_order SET status = 2, channel_trade_no = ?, paid_at = ?, updated_at = ? "
                        + "WHERE order_no = ? AND status IN (0, 1)",
                transactionId, paidAt, paidAt, orderNo);
    }

    public int markClosed(String orderNo, LocalDateTime now) {
        return jdbc.update("UPDATE app_order SET status = 3, closed_at = ?, updated_at = ? "
                + "WHERE order_no = ? AND status IN (0, 1)", now, now, orderNo);
    }

    /** 已支付订单转已退款；条件更新保证重复退款不会重复扣权益。 */
    public int markRefunded(String orderNo, LocalDateTime now) {
        return jdbc.update("UPDATE app_order SET status = 5, refund_status = 2, updated_at = ? "
                        + "WHERE order_no = ? AND status = 2",
                now, orderNo);
    }

    public List<PaymentOrder> listByUser(long userId, int limit) {
        return jdbc.query("SELECT " + COLUMNS + " FROM app_order WHERE user_id = ? ORDER BY id DESC LIMIT "
                        + Math.max(1, Math.min(limit, 100)),
                MAPPER, userId);
    }
}

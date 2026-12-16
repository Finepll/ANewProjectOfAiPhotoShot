package com.photoshot.demo.payment.dao;

import com.photoshot.demo.payment.entity.UserMember;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 用户会员 DAO（app_user_member）。 */
@Repository
@RequiredArgsConstructor
public class UserMemberDao {

    private static final String COLUMNS = "id, user_id, plan_code, plan_snapshot, status, effective_at, expire_at, order_no";

    private static final RowMapper<UserMember> MAPPER = (rs, rowNum) -> {
        UserMember member = new UserMember();
        member.setId(rs.getLong("id"));
        member.setUserId(rs.getLong("user_id"));
        member.setPlanCode(rs.getString("plan_code"));
        member.setPlanSnapshot(rs.getString("plan_snapshot"));
        member.setStatus(rs.getInt("status"));
        member.setEffectiveAt(rs.getTimestamp("effective_at").toLocalDateTime());
        member.setExpireAt(rs.getTimestamp("expire_at") == null ? null : rs.getTimestamp("expire_at").toLocalDateTime());
        member.setOrderNo(rs.getString("order_no"));
        return member;
    };

    private final JdbcTemplate jdbc;

    public Optional<UserMember> findActive(long userId, LocalDateTime now) {
        List<UserMember> list = jdbc.query("SELECT " + COLUMNS + " FROM app_user_member "
                        + "WHERE user_id = ? AND status = 1 AND (expire_at IS NULL OR expire_at > ?) "
                        + "ORDER BY id DESC LIMIT 1",
                MAPPER, userId, now);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    public void insert(long userId, String planCode, String planSnapshot, LocalDateTime effectiveAt,
                       LocalDateTime expireAt, String orderNo, LocalDateTime now) {
        jdbc.update("INSERT INTO app_user_member (user_id, plan_code, plan_snapshot, status, effective_at, expire_at, "
                        + "order_no, created_at, updated_at) VALUES (?, ?, ?, 1, ?, ?, ?, ?, ?)",
                userId, planCode, planSnapshot, effectiveAt, expireAt, orderNo, now, now);
    }

    /** 该订单是否已经写入过会员记录（人工补发时用于避免重复延长）。 */
    public boolean existsByOrderNo(String orderNo) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(1) FROM app_user_member WHERE order_no = ?", Integer.class, orderNo);
        return count != null && count > 0;
    }

    public void extend(long id, String planCode, String planSnapshot, LocalDateTime expireAt, String orderNo,
                       LocalDateTime now) {
        jdbc.update("UPDATE app_user_member SET plan_code = ?, plan_snapshot = ?, expire_at = ?, order_no = ?, "
                        + "updated_at = ? WHERE id = ?",
                planCode, planSnapshot, expireAt, orderNo, now, id);
    }

    /** 退款时扣回本单对应的会员时长；扣到当前时间以前则直接回收。 */
    public void shortenOrRecycle(long id, LocalDateTime newExpireAt, LocalDateTime now) {
        // 数据库 DATETIME 可能按秒取整；给 1 秒容差，避免退款后仍残留“有效”会员。
        if (newExpireAt == null || !newExpireAt.isAfter(now.plusSeconds(1))) {
            jdbc.update("UPDATE app_user_member SET status = 2, expire_at = ?, updated_at = ? WHERE id = ?",
                    now, now, id);
            return;
        }
        jdbc.update("UPDATE app_user_member SET expire_at = ?, updated_at = ? WHERE id = ?",
                newExpireAt, now, id);
    }
}

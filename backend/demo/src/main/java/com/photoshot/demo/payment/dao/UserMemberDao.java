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

    public void extend(long id, String planCode, String planSnapshot, LocalDateTime expireAt, String orderNo,
                       LocalDateTime now) {
        jdbc.update("UPDATE app_user_member SET plan_code = ?, plan_snapshot = ?, expire_at = ?, order_no = ?, "
                        + "updated_at = ? WHERE id = ?",
                planCode, planSnapshot, expireAt, orderNo, now, id);
    }
}

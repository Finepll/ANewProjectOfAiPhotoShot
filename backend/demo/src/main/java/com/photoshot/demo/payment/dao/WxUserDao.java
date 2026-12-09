package com.photoshot.demo.payment.dao;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 用户与微信 openid 的绑定（app_user_wechat）。
 * 单独建表，避免把微信标识混进账号主表；openid 只用于支付下单。
 */
@Repository
@RequiredArgsConstructor
public class WxUserDao {

    private final JdbcTemplate jdbc;

    public Optional<String> findOpenid(long userId) {
        List<String> list = jdbc.query("SELECT openid FROM app_user_wechat WHERE user_id = ?",
                (rs, rowNum) -> rs.getString("openid"), userId);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    public void upsert(long userId, String openid, String unionid, LocalDateTime now) {
        int updated = jdbc.update("UPDATE app_user_wechat SET openid = ?, unionid = ?, updated_at = ? WHERE user_id = ?",
                openid, unionid, now, userId);
        if (updated == 0) {
            jdbc.update("INSERT INTO app_user_wechat (user_id, openid, unionid, created_at, updated_at) "
                    + "VALUES (?, ?, ?, ?, ?)", userId, openid, unionid, now, now);
        }
    }
}

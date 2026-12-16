package com.photoshot.demo.admin.member.dao;

import com.photoshot.demo.payment.entity.MemberPlan;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** 会员规格管理端 DAO（F-ADM-05）。所有写操作都落 app_member_plan。 */
@Repository
@RequiredArgsConstructor
public class AdminMemberPlanDao {

    private static final String COLUMNS = "id, plan_code, plan_name, plan_type, price, origin_price, duration_days, "
            + "quota_gain, model_tier, export_max_edge, benefits_json, upgrade_policy, tag, recommend, status, "
            + "version, effective_at, updated_by, created_at, updated_at";

    private static final RowMapper<MemberPlan> MAPPER = (rs, rowNum) -> {
        MemberPlan plan = new MemberPlan();
        plan.setId(rs.getLong("id"));
        plan.setPlanCode(rs.getString("plan_code"));
        plan.setPlanName(rs.getString("plan_name"));
        plan.setPlanType(rs.getInt("plan_type"));
        plan.setPrice(rs.getBigDecimal("price"));
        plan.setOriginPrice(rs.getBigDecimal("origin_price"));
        plan.setDurationDays(rs.getInt("duration_days"));
        plan.setQuotaGain(rs.getInt("quota_gain"));
        plan.setModelTier(rs.getString("model_tier"));
        plan.setExportMaxEdge(rs.getInt("export_max_edge"));
        plan.setBenefitsJson(rs.getString("benefits_json"));
        plan.setUpgradePolicy(rs.getString("upgrade_policy"));
        plan.setTag(rs.getString("tag"));
        plan.setRecommend(rs.getInt("recommend"));
        plan.setStatus(rs.getInt("status"));
        plan.setVersion(rs.getInt("version"));
        plan.setEffectiveAt(rs.getTimestamp("effective_at") == null ? null
                : rs.getTimestamp("effective_at").toLocalDateTime());
        plan.setUpdatedBy(rs.getString("updated_by"));
        plan.setCreatedAt(rs.getTimestamp("created_at") == null ? null
                : rs.getTimestamp("created_at").toLocalDateTime());
        plan.setUpdatedAt(rs.getTimestamp("updated_at") == null ? null
                : rs.getTimestamp("updated_at").toLocalDateTime());
        return plan;
    };

    private final JdbcTemplate jdbc;

    public List<MemberPlan> listAll() {
        return jdbc.query("SELECT " + COLUMNS + " FROM app_member_plan ORDER BY id ASC", MAPPER);
    }

    public Optional<MemberPlan> findByCode(String planCode) {
        List<MemberPlan> list = jdbc.query("SELECT " + COLUMNS
                        + " FROM app_member_plan WHERE plan_code = ?",
                MAPPER, planCode);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    public boolean codeExists(String planCode) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(1) FROM app_member_plan WHERE plan_code = ?", Integer.class, planCode);
        return count != null && count > 0;
    }

    public void insert(MemberPlan plan, String operator, LocalDateTime now) {
        jdbc.update("INSERT INTO app_member_plan (plan_code, plan_name, plan_type, price, origin_price, "
                        + "duration_days, quota_gain, model_tier, export_max_edge, benefits_json, upgrade_policy, "
                        + "tag, recommend, status, version, effective_at, updated_by, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?)",
                plan.getPlanCode(), plan.getPlanName(), plan.getPlanType(), plan.getPrice(),
                plan.getOriginPrice(), plan.getDurationDays(), plan.getQuotaGain(), plan.getModelTier(),
                plan.getExportMaxEdge(), plan.getBenefitsJson(), plan.getUpgradePolicy(), plan.getTag(),
                plan.getRecommend(), plan.getStatus(), plan.getEffectiveAt(), operator, now, now);
    }

    public int update(MemberPlan plan, String operator, LocalDateTime now) {
        return jdbc.update("UPDATE app_member_plan SET plan_name = ?, plan_type = ?, price = ?, origin_price = ?, "
                        + "duration_days = ?, quota_gain = ?, model_tier = ?, export_max_edge = ?, benefits_json = ?, "
                        + "upgrade_policy = ?, tag = ?, recommend = ?, status = ?, effective_at = ?, "
                        + "updated_by = ?, updated_at = ?, version = version + 1 WHERE plan_code = ?",
                plan.getPlanName(), plan.getPlanType(), plan.getPrice(), plan.getOriginPrice(),
                plan.getDurationDays(), plan.getQuotaGain(), plan.getModelTier(), plan.getExportMaxEdge(),
                plan.getBenefitsJson(), plan.getUpgradePolicy(), plan.getTag(), plan.getRecommend(),
                plan.getStatus(), plan.getEffectiveAt(), operator, now, plan.getPlanCode());
    }

    public int updateStatus(String planCode, int status, String operator, LocalDateTime now) {
        return jdbc.update("UPDATE app_member_plan SET status = ?, updated_by = ?, updated_at = ?, "
                        + "version = version + 1 WHERE plan_code = ?",
                status, operator, now, planCode);
    }

    public int deleteByCode(String planCode) {
        return jdbc.update("DELETE FROM app_member_plan WHERE plan_code = ?", planCode);
    }

    public long countOrders(String planCode) {
        Long count = jdbc.queryForObject("SELECT COUNT(1) FROM app_order WHERE plan_code = ?",
                Long.class, planCode);
        return count == null ? 0 : count;
    }

    public long countMemberships(String planCode) {
        Long count = jdbc.queryForObject("SELECT COUNT(1) FROM app_user_member WHERE plan_code = ?",
                Long.class, planCode);
        return count == null ? 0 : count;
    }
}

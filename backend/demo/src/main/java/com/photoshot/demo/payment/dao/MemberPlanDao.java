package com.photoshot.demo.payment.dao;

import com.photoshot.demo.payment.entity.MemberPlan;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 会员规格 DAO（价格、权益全部以服务端数据库为准）。 */
@Repository
@RequiredArgsConstructor
public class MemberPlanDao {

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
        plan.setEffectiveAt(rs.getTimestamp("effective_at") == null ? null : rs.getTimestamp("effective_at").toLocalDateTime());
        plan.setUpdatedBy(rs.getString("updated_by"));
        plan.setCreatedAt(rs.getTimestamp("created_at") == null ? null : rs.getTimestamp("created_at").toLocalDateTime());
        plan.setUpdatedAt(rs.getTimestamp("updated_at") == null ? null : rs.getTimestamp("updated_at").toLocalDateTime());
        return plan;
    };

    private final JdbcTemplate jdbc;

    public Optional<MemberPlan> findByCode(String planCode) {
        List<MemberPlan> list = jdbc.query("SELECT " + COLUMNS + " FROM app_member_plan WHERE plan_code = ?",
                MAPPER, planCode);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    public List<MemberPlan> listActive() {
        return jdbc.query("SELECT " + COLUMNS + " FROM app_member_plan WHERE status = 1 "
                + "AND plan_code IN ('PL-STD', 'PL-HIGH') "
                + "AND (effective_at IS NULL OR effective_at <= NOW()) "
                + "ORDER BY recommend DESC, id ASC", MAPPER);
    }
}

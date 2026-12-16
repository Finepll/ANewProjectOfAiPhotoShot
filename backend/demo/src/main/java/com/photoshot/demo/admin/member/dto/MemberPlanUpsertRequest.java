package com.photoshot.demo.admin.member.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * 会员规格新增 / 编辑请求（F-ADM-05）。
 * 会员档位只有两档：STANDARD=普通会员，HIGH=超级会员。
 */
public record MemberPlanUpsertRequest(
        @Size(max = 32, message = "规格编号最长 32 位")
        @Pattern(regexp = "^$|^PL-[A-Z0-9-]{2,29}$", message = "规格编号格式应为 PL- 开头的字母数字")
        String planCode,

        @NotBlank(message = "请填写规格名称")
        @Size(max = 64, message = "规格名称最长 64 字")
        String planName,

        /** 1=会员（按天） 2=单次包（按次） */
        @NotNull(message = "请选择规格类型")
        @Min(value = 1, message = "规格类型不合法")
        @Max(value = 2, message = "规格类型不合法")
        Integer planType,

        @NotNull(message = "请填写售价")
        @DecimalMin(value = "0.01", message = "售价必须大于 0 元")
        @Digits(integer = 6, fraction = 2, message = "售价格式不正确")
        BigDecimal price,

        @NotNull(message = "请填写原价")
        @DecimalMin(value = "0.00", message = "原价不能为负数")
        @Digits(integer = 6, fraction = 2, message = "原价格式不正确")
        BigDecimal originPrice,

        @NotNull(message = "请填写有效天数")
        @Min(value = 0, message = "有效天数不能为负数")
        @Max(value = 3650, message = "有效天数不能超过 3650 天")
        Integer durationDays,

        @NotNull(message = "请填写赠送额度")
        @Min(value = 0, message = "赠送额度不能为负数")
        @Max(value = 100000, message = "赠送额度不能超过 100000")
        Integer quotaGain,

        @NotBlank(message = "请选择会员档位")
        @Pattern(regexp = "STANDARD|HIGH", message = "会员档位仅支持普通（STANDARD）或超级（HIGH）")
        String modelTier,

        @NotNull(message = "请填写导出长边上限")
        @Min(value = 600, message = "导出长边不能小于 600")
        @Max(value = 6000, message = "导出长边不能超过 6000")
        Integer exportMaxEdge,

        @NotEmpty(message = "至少配置一项会员权益")
        List<@NotBlank(message = "权益项不能为空") @Size(max = 64, message = "单项权益最长 64 字") String> benefits,

        @Size(max = 64, message = "升级折算说明最长 64 字")
        String upgradePolicy,

        @Size(max = 16, message = "标签最长 16 字")
        String tag,

        boolean recommend,
        boolean status,

        /** yyyy-MM-dd HH:mm 或 yyyy-MM-ddTHH:mm；为空表示立即生效 */
        String effectiveAt
) {
}

package com.photoshot.demo.admin.template.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/** 背景模板新增 / 编辑请求（F-ADM-01）。 */
public record TemplateUpsertRequest(
        @Size(max = 32, message = "模板编号最长 32 位")
        @Pattern(regexp = "^$|^[A-Za-z0-9][A-Za-z0-9_-]{1,31}$", message = "模板编号格式不合法")
        String templateCode,

        @NotBlank(message = "请填写模板名称")
        @Size(max = 64, message = "模板名称最长 64 字")
        String templateName,

        @NotBlank(message = "请选择模板分类")
        @Size(max = 32, message = "模板分类最长 32 字")
        String category,

        @Size(max = 120, message = "场景描述最长 120 字")
        String sceneDesc,

        List<@Size(max = 20, message = "单个标签最长 20 字") String> tags,

        @Size(max = 16, message = "素材版本最长 16 字")
        String bundleVersion,

        @NotNull(message = "请填写素材体积")
        @DecimalMin(value = "0.00", message = "素材体积不能为负数")
        @Digits(integer = 6, fraction = 2, message = "素材体积格式不正确")
        BigDecimal bundleSizeMb,

        @NotBlank(message = "请先上传并选择封面图片")
        @Size(max = 200, message = "封面对象键最长 200 位")
        String previewKey,

        @NotBlank(message = "请登记版权来源")
        @Size(max = 64, message = "版权来源最长 64 字")
        String copyrightSource,

        @Size(max = 120, message = "规格说明最长 120 字")
        String specText,

        @Size(max = 200, message = "底图资源说明最长 200 字")
        String assetDesc,

        boolean supportBlur,
        boolean supportStylize,

        @Min(value = 0, message = "封面档位不合法")
        @Max(value = 3, message = "封面档位不合法")
        Integer coverTone,

        @Min(value = 0, message = "排序值不能为负数")
        @Max(value = 99999, message = "排序值过大")
        Integer sortNo,

        boolean status
) {
}

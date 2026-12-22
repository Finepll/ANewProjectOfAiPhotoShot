package com.photoshot.demo.admin.sticker.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 单张图像贴纸新增 / 编辑请求（F-ADM-01）。 */
public record StickerUpsertRequest(
        @Size(max = 32, message = "贴纸编号最长 32 位")
        @Pattern(regexp = "^$|^[A-Za-z0-9][A-Za-z0-9_-]{1,31}$", message = "贴纸编号格式不合法")
        String stickerCode,

        @NotBlank(message = "请填写贴纸名称")
        @Size(max = 64, message = "贴纸名称最长 64 字")
        String stickerName,

        @NotBlank(message = "请先上传并选择贴纸图片")
        @Size(max = 300, message = "贴纸对象键过长")
        String objectKey,

        @Min(value = 0, message = "排序值不能为负数")
        @Max(value = 99999, message = "排序值过大")
        Integer sortNo,

        boolean status
) {
}

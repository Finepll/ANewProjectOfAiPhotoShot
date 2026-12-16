package com.photoshot.demo.admin.member.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 后台退款审批请求（F-ADM-07）。
 * APPROVE=通过当前审批节点；REJECT=驳回。
 */
public record RefundDecisionRequest(
        @NotBlank(message = "请选择审批动作")
        @Pattern(regexp = "APPROVE|REJECT", message = "审批动作仅支持 APPROVE 或 REJECT")
        String action,

        @NotBlank(message = "审批意见 / 驳回理由不能为空")
        @Size(max = 300, message = "审批意见最长 300 字")
        String opinion,

        /** 是否回收未消费额度与会员时长；仅通过时生效，默认回收 */
        Boolean recycle
) {
}

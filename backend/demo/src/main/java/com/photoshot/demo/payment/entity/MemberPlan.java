package com.photoshot.demo.payment.entity;

import lombok.Data;

import java.math.BigDecimal;

/** 会员规格（app_member_plan，F-PAY-01）。价格只从服务端读取。 */
@Data
public class MemberPlan {

    private Long id;
    private String planCode;
    private String planName;
    /** 1=会员（按天） 2=单次包（按次） */
    private Integer planType;
    private BigDecimal price;
    private BigDecimal originPrice;
    private Integer durationDays;
    private Integer quotaGain;
    private String modelTier;
    private Integer exportMaxEdge;
    private String benefitsJson;
    private String tag;
    private Integer recommend;
    /** 1上架 0下架 */
    private Integer status;
}

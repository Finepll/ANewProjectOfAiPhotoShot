package com.photoshot.demo.payment.entity;

import lombok.Data;

import java.time.LocalDateTime;

/** 用户会员状态（app_user_member）。 */
@Data
public class UserMember {

    private Long id;
    private Long userId;
    private String planCode;
    /** 下单时的规格快照 JSON */
    private String planSnapshot;
    /** 1生效 0已过期 2已回收 */
    private Integer status;
    private LocalDateTime effectiveAt;
    private LocalDateTime expireAt;
    private String orderNo;
}

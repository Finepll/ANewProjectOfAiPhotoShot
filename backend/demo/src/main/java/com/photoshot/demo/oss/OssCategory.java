package com.photoshot.demo.oss;

import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;

import java.util.Locale;

/**
 * OSS 素材分类。分类同时决定对象键前缀，避免背景图、贴纸和模板混在同一目录。
 */
public enum OssCategory {

    BACKGROUND("backgrounds"),
    STICKER("stickers"),
    TEMPLATE("templates"),
    MODEL("models"),
    OTHER("misc");

    private final String prefix;

    OssCategory(String prefix) {
        this.prefix = prefix;
    }

    public String prefix() {
        return prefix;
    }

    public static OssCategory parse(String value) {
        if (value == null || value.isBlank()) {
            return OTHER;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw BizException.of(ErrorCodes.FILE_INVALID,
                    "分类不合法，仅支持 BACKGROUND / STICKER / TEMPLATE / MODEL / OTHER");
        }
    }
}

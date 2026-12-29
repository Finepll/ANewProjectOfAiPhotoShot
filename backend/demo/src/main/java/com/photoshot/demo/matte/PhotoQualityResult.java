package com.photoshot.demo.matte;

import java.util.List;

/**
 * 本地照片质检结果：暴露人数、清晰度与曝光指标。
 * 仅在本次 HTTP 响应中返回，不落数据库、不写 OSS。
 */
public record PhotoQualityResult(
        int faceCount,
        boolean multiFace,
        double blurScore,
        String sharpness,
        double brightness,
        String exposure,
        Boolean frontal,
        String pose,
        Double yaw,
        Double roll,
        Double pitch,
        boolean passed,
        List<String> issues,
        int width,
        int height
) {
}

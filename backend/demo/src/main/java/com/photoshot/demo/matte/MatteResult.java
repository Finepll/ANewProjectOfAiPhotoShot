package com.photoshot.demo.matte;

/**
 * 抠图结果：透明 PNG 以 Base64 回传，小程序写入本地临时文件后交给 Canvas。
 * 该对象只存在于本次 HTTP 响应中，不落数据库、不写 OSS。
 */
public record MatteResult(
        String imageBase64,
        String mimeType,
        String engine,
        int width,
        int height,
        int bytes
) {
}

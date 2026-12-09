package com.photoshot.demo.oss;

import java.time.LocalDateTime;

/**
 * OSS 上传结果。id 是 app_oss_object 留痕记录主键，url 已同步写入数据库。
 */
public record OssUploadResult(
        long id,
        String bucket,
        String objectKey,
        String url,
        String contentType,
        long size,
        String etag,
        String category,
        LocalDateTime createdAt
) {
}

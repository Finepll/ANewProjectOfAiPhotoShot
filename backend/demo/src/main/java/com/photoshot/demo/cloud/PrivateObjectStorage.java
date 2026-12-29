package com.photoshot.demo.cloud;

/** 私有桶对象存储接口：生产走阿里云 OSS，测试可替换为内存实现。 */
public interface PrivateObjectStorage {

    boolean configured();

    String bucket();

    StoredObject putInput(String taskNo, byte[] bytes, String contentType, String extension, long userId);

    StoredObject putResult(String taskNo, byte[] bytes, String contentType, String extension, long userId);

    void delete(String objectKey);

    byte[] getObject(String objectKey);

    String signedGetUrl(String objectKey, int expireSeconds);

    record StoredObject(String bucket, String key, String canonicalUrl, String contentType, long size,
                        String sha256, String etag) {
    }
}

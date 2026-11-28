package com.github.chenzm77.media.infrastructure.adapter.oss;

import com.aliyun.oss.ClientException;
import com.aliyun.oss.HttpMethod;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.GeneratePresignedUrlRequest;
import com.aliyun.oss.model.ObjectMetadata;
import com.github.chenzm77.media.app.acl.ObjectStorageProvider;
import com.github.chenzm77.media.app.acl.SignedUrl;
import com.github.chenzm77.media.domain.asset.model.vo.StorageScope;
import com.github.chenzm77.media.domain.asset.model.vo.StorageObjectMetadata;
import com.github.chenzm77.media.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.net.URL;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
public class AliyunOssObjectStorageProvider implements ObjectStorageProvider {

    @Resource
    private OSS ossClient;
    @Value("${aliyun.oss.endpoint}")
    private String endpoint;
    @Value("${aliyun.oss.public-bucket-name}")
    private String publicBucketName;
    @Value("${aliyun.oss.private-bucket-name}")
    private String privateBucketName;
    @Value("${aliyun.oss.public-base-url:}")
    private String publicBaseUrl;
    @Value("${aliyun.oss.upload-url-ttl-seconds:600}")
    private long uploadUrlTtlSeconds;
    @Value("${aliyun.oss.download-url-ttl-seconds:300}")
    private long downloadUrlTtlSeconds;

    @Override
    public SignedUrl authorizeUpload(StorageScope storageScope, String objectKey, String contentType) {
        try {
            long expiresAt = Instant.now().getEpochSecond() + uploadUrlTtlSeconds;
            Map<String, String> requiredHeaders = new LinkedHashMap<>();
            requiredHeaders.put("Content-Type", contentType);
            requiredHeaders.put("x-oss-forbid-overwrite", "true");
            GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(
                    bucketName(storageScope), objectKey, HttpMethod.PUT);
            request.setExpiration(Date.from(Instant.ofEpochSecond(expiresAt)));
            requiredHeaders.forEach(request::addHeader);
            URL url = ossClient.generatePresignedUrl(request);
            return new SignedUrl(url.toString(), expiresAt, requiredHeaders);
        } catch (OSSException | ClientException e) {
            log.error("OSS authorize upload failed, storageScope={}, objectKey={}", storageScope, objectKey, e);
            throw new AppException(
                    ResponseCode.OSS_SERVICE_ERROR.getCode(),
                    ResponseCode.OSS_SERVICE_ERROR.getInfo(),
                    ResponseCode.OSS_SERVICE_ERROR.getCategory());
        }
    }

    @Override
    public StorageObjectMetadata inspect(StorageScope storageScope, String objectKey) {
        try {
            String bucketName = bucketName(storageScope);
            if (!ossClient.doesObjectExist(bucketName, objectKey)) {
                throw new AppException(
                        ResponseCode.OBJECT_NOT_FOUND.getCode(),
                        ResponseCode.OBJECT_NOT_FOUND.getInfo(),
                        ResponseCode.OBJECT_NOT_FOUND.getCategory());
            }
            ObjectMetadata metadata = ossClient.getObjectMetadata(bucketName, objectKey);
            return new StorageObjectMetadata(metadata.getContentLength(), metadata.getContentType(), metadata.getETag());
        } catch (AppException e) {
            throw e;
        } catch (OSSException | ClientException e) {
            log.error("OSS inspect object failed, storageScope={}, objectKey={}", storageScope, objectKey, e);
            throw new AppException(
                    ResponseCode.OSS_SERVICE_ERROR.getCode(),
                    ResponseCode.OSS_SERVICE_ERROR.getInfo(),
                    ResponseCode.OSS_SERVICE_ERROR.getCategory());
        }
    }

    @Override
    public String publicUrl(StorageScope storageScope, String objectKey) {
        if (storageScope != StorageScope.PUBLIC) {
            throw new AppException(
                    ResponseCode.ASSET_NOT_PUBLIC.getCode(),
                    ResponseCode.ASSET_NOT_PUBLIC.getInfo(),
                    ResponseCode.ASSET_NOT_PUBLIC.getCategory());
        }
        String baseUrl = publicBaseUrl;
        if (baseUrl == null || baseUrl.trim().isEmpty()) {
            String endpointHost = endpoint.replaceFirst("^https?://", "");
            baseUrl = "https://" + publicBucketName + "." + endpointHost;
        }
        return baseUrl.replaceFirst("/+$", "") + "/" + objectKey;
    }

    @Override
    public SignedUrl authorizeDownload(StorageScope storageScope, String objectKey) {
        if (storageScope != StorageScope.PRIVATE) {
            throw new AppException(
                    ResponseCode.ASSET_NOT_PRIVATE.getCode(),
                    ResponseCode.ASSET_NOT_PRIVATE.getInfo(),
                    ResponseCode.ASSET_NOT_PRIVATE.getCategory());
        }
        try {
            long expiresAt = Instant.now().getEpochSecond() + downloadUrlTtlSeconds;
            GeneratePresignedUrlRequest request = new GeneratePresignedUrlRequest(
                    privateBucketName, objectKey, HttpMethod.GET);
            request.setExpiration(Date.from(Instant.ofEpochSecond(expiresAt)));
            URL url = ossClient.generatePresignedUrl(request);
            return new SignedUrl(url.toString(), expiresAt, Map.of());
        } catch (OSSException | ClientException e) {
            log.error("OSS authorize download failed, objectKey={}", objectKey, e);
            throw new AppException(
                    ResponseCode.OSS_SERVICE_ERROR.getCode(),
                    ResponseCode.OSS_SERVICE_ERROR.getInfo(),
                    ResponseCode.OSS_SERVICE_ERROR.getCategory());
        }
    }

    @Override
    public void delete(StorageScope storageScope, String objectKey) {
        try {
            ossClient.deleteObject(bucketName(storageScope), objectKey);
        } catch (OSSException | ClientException e) {
            log.error("OSS delete object failed, storageScope={}, objectKey={}", storageScope, objectKey, e);
            throw new AppException(
                    ResponseCode.OSS_SERVICE_ERROR.getCode(),
                    ResponseCode.OSS_SERVICE_ERROR.getInfo(),
                    ResponseCode.OSS_SERVICE_ERROR.getCategory());
        }
    }

    private String bucketName(StorageScope storageScope) {
        return storageScope == StorageScope.PRIVATE ? privateBucketName : publicBucketName;
    }
}

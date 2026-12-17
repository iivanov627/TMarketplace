package com.example.catalog.adapter.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

@Component
public class S3ProductImageStorage {

    private final S3Client s3;
    private final String bucket;

    public S3ProductImageStorage(
            S3Client s3,
            @Value("${S3_BUCKET:product-images}") String bucket
    ) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    public void upload(String key, String contentType, byte[] bytes) {
        s3.putObject(
                request -> request.bucket(bucket)
                        .key(key)
                        .contentType(contentType),
                RequestBody.fromBytes(bytes)
        );
    }

    public void delete(String key) {
        s3.deleteObject(request -> request.bucket(bucket).key(key));
    }

    public ResponseBytes<GetObjectResponse> read(String key) {
        return s3.getObjectAsBytes(request -> request.bucket(bucket).key(key));
    }
}
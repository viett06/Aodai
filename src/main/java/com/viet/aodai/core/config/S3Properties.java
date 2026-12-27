package com.viet.aodai.core.config;

import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/** Cấu hình S3, lấy từ biến môi trường AWS_* (xem application.properties). */
@Getter
@Component
public class S3Properties {
    private final String accessKey;
    private final String secretKey;
    private final String region;
    private final String bucketName;

    public S3Properties(@Value("${aws.access.key}") String accessKey,
                        @Value("${aws.secret.key}") String secretKey,
                        @Value("${aws.region}") String region,
                        @Value("${aws.bucket.name}") String bucketName) {
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        this.region = region;
        this.bucketName = bucketName;
    }

    public List<String> missingVariables() {
        List<String> missing = new ArrayList<>();
        if (!StringUtils.hasText(accessKey)) missing.add("AWS_ACCESS_KEY");
        if (!StringUtils.hasText(secretKey)) missing.add("AWS_SECRET_KEY");
        if (!StringUtils.hasText(bucketName)) missing.add("AWS_BUCKET_NAME");
        return missing;
    }

    public String baseUrl() {
        return "https://" + bucketName + ".s3." + region + ".amazonaws.com/";
    }
}

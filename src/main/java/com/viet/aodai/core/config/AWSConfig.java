package com.viet.aodai.core.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.time.Duration;

@Slf4j
@Configuration
public class AWSConfig {

    @Bean
    public S3Client s3Client(S3Properties properties){
        return S3Client.builder()
                .region(Region.of(properties.getRegion()))
                .credentialsProvider(credentials(properties))
                // upload chạy trong transaction, không để S3 treo giữ kết nối database quá lâu
                .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(30)))
                .build();
    }

    // Thiếu biến môi trường thì app vẫn chạy, chỉ phần upload ảnh báo lỗi (xem FileUpload)
    private AwsCredentialsProvider credentials(S3Properties properties) {
        if (!properties.missingVariables().isEmpty()) {
            log.warn("S3 is not configured, product images cannot be uploaded. Missing: {}",
                    properties.missingVariables());
            return AnonymousCredentialsProvider.create();
        }
        return StaticCredentialsProvider.create(
                AwsBasicCredentials.create(properties.getAccessKey(), properties.getSecretKey()));
    }

}

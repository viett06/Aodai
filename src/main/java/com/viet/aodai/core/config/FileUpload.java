package com.viet.aodai.core.config;

import com.viet.aodai.core.common.exception.ImageStorageException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class FileUpload {

    // Bucket policy chỉ cần mở quyền đọc công khai cho thư mục này
    private static final String FOLDER = "products/";

    // Đuôi file lấy theo loại ảnh, không lấy từ tên file người dùng gửi lên
    private static final Map<String, String> IMAGE_EXTENSIONS = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp"
    );

    private final S3Properties properties;

    private final S3Client s3Client;

    public static boolean isSupportedImage(MultipartFile file){
        return !file.isEmpty() && file.getContentType() != null
                && IMAGE_EXTENSIONS.containsKey(file.getContentType());
    }

    /** Upload ảnh và trả về URL. Nếu transaction hiện tại bị rollback thì ảnh cũng được xóa. */
    public String uploadFile(MultipartFile file){
        if (!isSupportedImage(file)) {
            throw new IllegalArgumentException("Unsupported image type: " + file.getContentType());
        }
        if (!properties.missingVariables().isEmpty()) {
            log.error("Cannot upload image, S3 is not configured. Missing: {}", properties.missingVariables());
            throw new ImageStorageException("Image storage is not configured");
        }

        String key = FOLDER + UUID.randomUUID() + "." + IMAGE_EXTENSIONS.get(file.getContentType());

        try{
            // Không gửi ACL: bucket mới mặc định tắt ACL và từ chối request có ACL
            PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                    .bucket(properties.getBucketName())
                    .key(key)
                    .contentType(file.getContentType())
                    .build();
            s3Client.putObject(putObjectRequest, RequestBody.fromBytes(file.getBytes()));
        } catch (IOException | SdkException e){
            log.error("Failed to upload image to S3 bucket {}", properties.getBucketName(), e);
            throw new ImageStorageException("Could not upload image, please try again later", e);
        }

        String url = properties.baseUrl() + key;
        deleteIfRolledBack(url);
        return url;
    }

    /** Xóa ảnh do uploadFile tạo ra. Lỗi S3 chỉ ghi log, vì ảnh thừa không ảnh hưởng dữ liệu. */
    public boolean deleteFile(String imgUrl){
        if (!imgUrl.startsWith(properties.baseUrl() + FOLDER)) {
            log.warn("Not an image of bucket {}, skip deleting: {}", properties.getBucketName(), imgUrl);
            return false;
        }

        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(properties.getBucketName())
                    .key(imgUrl.substring(properties.baseUrl().length()))
                    .build());
            return true;
        } catch (SdkException e) {
            log.error("Failed to delete image {}", imgUrl, e);
            return false;
        }
    }

    /** Xóa ảnh cũ sau khi transaction hiện tại lưu xong, để lỗi giữa chừng không làm mất ảnh đang dùng. */
    public void deleteAfterCommit(String imgUrl) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                deleteFile(imgUrl);
            }
        });
    }

    private void deleteIfRolledBack(String url) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    deleteFile(url);
                }
            }
        });
    }
}

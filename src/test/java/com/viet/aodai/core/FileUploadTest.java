package com.viet.aodai.core;

import com.viet.aodai.core.common.exception.ImageStorageException;
import com.viet.aodai.core.config.AWSConfig;
import com.viet.aodai.core.config.FileUpload;
import com.viet.aodai.core.config.S3Properties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FileUploadTest {

    private static final S3Properties CONFIGURED = new S3Properties("key", "secret", "ap-southeast-1", "shop");
    private static final S3Properties EMPTY = new S3Properties("", "", "ap-southeast-1", "");

    private final S3Client s3 = mock(S3Client.class);

    @Test
    void appStartsButUploadFailsWhenS3IsNotConfigured() {
        new AWSConfig().s3Client(EMPTY).close(); // không được ném lỗi lúc khởi động

        assertThat(EMPTY.missingVariables()).containsExactly("AWS_ACCESS_KEY", "AWS_SECRET_KEY", "AWS_BUCKET_NAME");
        assertThatThrownBy(() -> new FileUpload(EMPTY, s3)
                .uploadFile(new MockMultipartFile("image", "a.png", "image/png", new byte[]{1})))
                .isInstanceOf(ImageStorageException.class)
                .hasMessage("Image storage is not configured");
        verifyNoInteractions(s3);
    }

    @Test
    void deletesOnlyImagesOfThisBucket() {
        FileUpload fileUpload = new FileUpload(CONFIGURED, s3);

        assertThat(fileUpload.deleteFile("https://other.example.com/products/a.png")).isFalse();
        verifyNoInteractions(s3);

        assertThat(fileUpload.deleteFile("https://shop.s3.ap-southeast-1.amazonaws.com/products/a.png")).isTrue();
        ArgumentCaptor<DeleteObjectRequest> delete = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3).deleteObject(delete.capture());
        assertThat(delete.getValue().bucket()).isEqualTo("shop");
        assertThat(delete.getValue().key()).isEqualTo("products/a.png");
    }

    @Test
    void deleteReportsFailureInsteadOfThrowing() {
        when(s3.deleteObject(any(DeleteObjectRequest.class))).thenThrow(SdkClientException.create("S3 is down"));

        assertThat(new FileUpload(CONFIGURED, s3)
                .deleteFile("https://shop.s3.ap-southeast-1.amazonaws.com/products/a.png")).isFalse();
    }
}

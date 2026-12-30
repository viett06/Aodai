package com.viet.aodai.user.domain.request;

import jakarta.validation.constraints.Size;
import lombok.*;

// Email dùng để nhận OTP nên không đổi ở đây
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ProfileRequest {
    @Size(max = 100)
    private String fullName;
    @Size(max = 15)
    private String phoneNumber;

    private String address;
}

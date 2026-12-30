package com.viet.aodai.order.domain.response;

import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class OrderCustomerResponse {
    private String username;
    private String email;
    private String phoneNumber;
}

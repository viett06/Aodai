package com.viet.aodai.user.controller;


import com.viet.aodai.user.domain.request.ProfileRequest;
import com.viet.aodai.user.domain.request.RegisterRequest;
import com.viet.aodai.user.domain.response.UserResponse;
import com.viet.aodai.user.service.impl.UserServiceImpl;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/user/v1")
@RequiredArgsConstructor
public class UserController {
    private final UserServiceImpl userService;

    @PostMapping("/user")
    public ResponseEntity<UserResponse> createUser(@Valid @RequestBody RegisterRequest request){
        UserResponse userResponse = userService.createUser(request);
        return ResponseEntity.ok(userResponse);
    }
    // Hồ sơ có email, số điện thoại, địa chỉ nên chỉ chủ tài khoản và admin được xem.
    // authentication.name là subject của JWT, tức userId
    @GetMapping("/user/{userId}")
    @PreAuthorize("#userId.toString() == authentication.name or hasRole('ADMIN')")
    public ResponseEntity<UserResponse> getUser(@PathVariable("userId") UUID userId){
        UserResponse userResponse = userService.getUser(userId);
        return ResponseEntity.ok(userResponse);
    }

    // Chỉ chủ tài khoản được sửa
    @PutMapping("/user/{userId}")
    @PreAuthorize("#userId.toString() == authentication.name")
    public ResponseEntity<UserResponse> updateProfile(@PathVariable("userId") UUID userId,
                                                      @Valid @RequestBody ProfileRequest request){
        return ResponseEntity.ok(userService.updateProfile(userId, request));
    }

}

package com.viet.aodai.user.service.impl;


import com.viet.aodai.user.domain.enumeration.UserRole;
import com.viet.aodai.user.domain.enumeration.UserStatus;
import com.viet.aodai.user.domain.entity.User;
import com.viet.aodai.core.common.exception.DuplicateResourceException;
import com.viet.aodai.core.common.exception.UserNotFoundException;
import com.viet.aodai.user.domain.mapper.UserMapper;
import com.viet.aodai.user.domain.request.ProfileRequest;
import com.viet.aodai.user.domain.request.RegisterRequest;
import com.viet.aodai.user.domain.response.UserResponse;
import com.viet.aodai.user.repository.UserRepository;
import com.viet.aodai.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;


@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    public UserResponse createUser(RegisterRequest request){
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new DuplicateResourceException("Username already exists");
        }
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new DuplicateResourceException("Email already exists");
        }

        User user = UserMapper.toUser(request);
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setStatus(UserStatus.ACTIVE);
        user.setRole(UserRole.CUSTOMER);
        userRepository.save(user);
        return UserMapper.toUserResponse(user);
    }

    @Override
    public UserResponse getUser(UUID userId){
        User user = userRepository.findUserById(userId).orElseThrow(()-> new UserNotFoundException("user not found"));
        return UserMapper.toUserResponse(user);
    }

    @Override
    @Transactional
    public UserResponse updateProfile(UUID userId, ProfileRequest request){
        User user = userRepository.findUserById(userId).orElseThrow(()-> new UserNotFoundException("user not found"));
        user.setFullName(request.getFullName());
        user.setPhoneNumber(request.getPhoneNumber());
        user.setAddress(request.getAddress());
        return UserMapper.toUserResponse(user);
    }

}

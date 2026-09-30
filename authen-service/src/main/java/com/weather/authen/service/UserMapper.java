package com.weather.authen.service;

import com.weather.authen.dto.response.UserResponse;
import com.weather.authen.entity.User;
import com.weather.authen.repository.SocialAccountRepository;
import com.weather.authen.repository.UserCredentialRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UserMapper {

    private final SocialAccountRepository socialAccountRepository;
    private final UserCredentialRepository credentialRepository;

    public UserResponse toResponse(User user) {
        var providers = socialAccountRepository.findByUserId(user.getId()).stream()
                .map(sa -> sa.getProvider().name())
                .distinct()
                .toList();
        return new UserResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getPhone(),
                user.getOrganization(),
                user.getAvatarUrl(),
                user.isEmailVerified(),
                user.isPhoneVerified(),
                user.roleNames(),
                providers,
                credentialRepository.existsById(user.getId()),
                user.getCreatedAt());
    }
}

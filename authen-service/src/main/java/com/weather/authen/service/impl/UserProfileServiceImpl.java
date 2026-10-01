package com.weather.authen.service.impl;

import com.weather.authen.dto.response.UserResponse;
import com.weather.authen.mapper.UserMapper;
import com.weather.authen.model.User;
import com.weather.authen.repository.SocialAccountRepository;
import com.weather.authen.repository.UserCredentialRepository;
import com.weather.authen.service.UserProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Đọc liên kết SSO và trạng thái mật khẩu của user rồi chuyển đổi qua {@link UserMapper}.
 */
@Service
@RequiredArgsConstructor
public class UserProfileServiceImpl implements UserProfileService {

    private final SocialAccountRepository socialAccountRepository;
    private final UserCredentialRepository credentialRepository;
    private final UserMapper userMapper;

    @Override
    public UserResponse buildResponse(User user) {
        return userMapper.toResponse(user,
                socialAccountRepository.findByUserId(user.getId()),
                credentialRepository.existsById(user.getId()));
    }
}

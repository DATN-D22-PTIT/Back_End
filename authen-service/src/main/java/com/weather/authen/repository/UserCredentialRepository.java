package com.weather.authen.repository;

import com.weather.authen.model.UserCredential;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Đổi mật khẩu compare-and-set nằm ở fragment {@link UserCredentialRepositoryCustom}.
 */
public interface UserCredentialRepository extends MongoRepository<UserCredential, String>,
        UserCredentialRepositoryCustom {
}

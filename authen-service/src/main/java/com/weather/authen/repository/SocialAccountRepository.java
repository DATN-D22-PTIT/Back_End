package com.weather.authen.repository;

import com.weather.authen.model.AuthProvider;
import com.weather.authen.model.SocialAccount;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Cập nhật sau mỗi lần đăng nhập SSO nằm ở fragment {@link SocialAccountRepositoryCustom}.
 */
public interface SocialAccountRepository extends MongoRepository<SocialAccount, String>,
        SocialAccountRepositoryCustom {

    Optional<SocialAccount> findByProviderAndProviderUserId(AuthProvider provider, String providerUserId);

    List<SocialAccount> findByUserId(String userId);

    /** Liên kết SSO của nhiều user một lượt (danh sách người dùng của trang quản trị). */
    List<SocialAccount> findByUserIdIn(Collection<String> userIds);
}

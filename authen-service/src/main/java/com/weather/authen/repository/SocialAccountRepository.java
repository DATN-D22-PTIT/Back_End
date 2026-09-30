package com.weather.authen.repository;

import com.weather.authen.entity.AuthProvider;
import com.weather.authen.entity.SocialAccount;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface SocialAccountRepository extends MongoRepository<SocialAccount, String> {

    Optional<SocialAccount> findByProviderAndProviderUserId(AuthProvider provider, String providerUserId);

    List<SocialAccount> findByUserId(String userId);
}

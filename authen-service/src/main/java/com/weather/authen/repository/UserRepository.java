package com.weather.authen.repository;

import com.weather.authen.model.User;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.Optional;

/**
 * email luôn được lưu chữ thường nên truy vấn khớp chính xác (dùng được index ux_users_email).
 * Các cập nhật từng trường ($set) nằm ở fragment {@link UserRepositoryCustom}.
 */
public interface UserRepository extends MongoRepository<User, String>, UserRepositoryCustom {

    Optional<User> findByEmail(String email);

    Optional<User> findByPhone(String phone);

    boolean existsByEmail(String email);

    boolean existsByPhone(String phone);

    /** Chỉ đọc họ tên (projection), dùng khi ghi nhật ký. */
    @Query(value = "{ '_id': ?0 }", fields = "{ 'fullName': 1 }")
    Optional<User> findNameById(String userId);
}

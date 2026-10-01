package com.weather.service1.repository.support;

import java.util.ArrayList;
import java.util.List;

/**
 * Kết quả một lượt bulk: số bản ghi thêm mới / cập nhật và các bản ghi bị MongoDB từ chối.
 *
 * @param upserted   số bản ghi được thêm mới qua upsert
 * @param modified   số bản ghi đã có bị thay đổi
 * @param rejections bản ghi bị từ chối (vd. hình học không hợp lệ)
 */
public record BulkResult(int upserted, int modified, List<Rejection> rejections) {

    public static final BulkResult EMPTY = new BulkResult(0, 0, List.of());

    public int rejected() {
        return rejections.size();
    }

    /** Cộng dồn kết quả của nhiều lượt bulk (số liệu cộng lại, danh sách từ chối nối tiếp). */
    public BulkResult plus(BulkResult other) {
        List<Rejection> all = new ArrayList<>(rejections);
        all.addAll(other.rejections);
        return new BulkResult(upserted + other.upserted, modified + other.modified, List.copyOf(all));
    }

    /** Bản ghi bị từ chối: _id (không xác định: "?"), mã lỗi và thông điệp gốc của MongoDB. */
    public record Rejection(String id, int code, String message) {
    }
}

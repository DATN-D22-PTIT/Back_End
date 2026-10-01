package com.weather.service1.repository.support;

import com.mongodb.bulk.BulkWriteError;
import com.mongodb.bulk.BulkWriteResult;
import org.springframework.data.mongodb.BulkOperationException;
import org.springframework.data.mongodb.core.BulkOperations;

import java.util.ArrayList;
import java.util.List;

/** Chạy một lượt bulk của repository custom và gom kết quả thành {@link BulkResult}. */
public final class BulkWriteSupport {

    private BulkWriteSupport() {
    }

    /**
     * Chạy bulk (một round trip); bản ghi nào bị MongoDB từ chối (vd. hình học không hợp lệ) chỉ được ghi nhận vào kết quả,
     * các bản ghi khác vẫn ghi (bulk không thứ tự). {@code ids.get(i)} = _id của thao tác thứ i; danh sách rỗng thì không gọi DB.
     */
    public static BulkResult execute(BulkOperations ops, List<String> ids) {
        if (ids.isEmpty()) {
            return BulkResult.EMPTY;
        }
        try {
            BulkWriteResult result = ops.execute();
            return new BulkResult(result.getUpserts().size(), result.getModifiedCount(), List.of());
        } catch (BulkOperationException e) {
            List<BulkResult.Rejection> rejections = new ArrayList<>();
            for (BulkWriteError err : e.getErrors()) {
                String id = err.getIndex() < ids.size() ? ids.get(err.getIndex()) : "?";
                rejections.add(new BulkResult.Rejection(id, err.getCode(), err.getMessage()));
            }
            return new BulkResult(e.getResult().getUpserts().size(), e.getResult().getModifiedCount(), List.copyOf(rejections));
        }
    }
}

package com.weather.hazelcast.dto.response;

/**
 * Thông tin một map. size là toàn cụm; các chỉ số hits/gets/puts/memory là của member hiện tại.
 */
public record MapStatsResponse(
        String name,
        boolean configured,
        int size,
        int ttlSeconds,
        int maxIdleSeconds,
        String evictionPolicy,
        String maxSizePolicy,
        int maxSize,
        int backupCount,
        long ownedEntryCount,
        long hits,
        long getOperationCount,
        long putOperationCount,
        long removeOperationCount,
        long ownedEntryMemoryCost,
        long backupEntryMemoryCost,
        long lastAccessTime,
        long lastUpdateTime) {
}

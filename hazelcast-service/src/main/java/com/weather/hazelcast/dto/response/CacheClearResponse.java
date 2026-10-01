package com.weather.hazelcast.dto.response;

public record CacheClearResponse(String map, String key, int removedEntries) {
}

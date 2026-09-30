package com.weather.hazelcast.dto;

public record CacheClearResponse(String map, String key, int removedEntries) {
}

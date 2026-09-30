package com.weather.hazelcast.dto;

import java.util.List;

public record CacheHealthResponse(
        String status,
        String clusterName,
        String instanceName,
        String clusterState,
        int memberCount,
        List<MemberInfo> members) {
}

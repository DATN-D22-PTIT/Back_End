package com.weather.hazelcast.dto.response;

import java.util.List;

public record CacheHealthResponse(
        String status,
        String clusterName,
        String instanceName,
        String clusterState,
        int memberCount,
        List<MemberInfo> members) {

    /** Một member trong cụm Hazelcast. */
    public record MemberInfo(String uuid, String address, boolean local, boolean liteMember, String version) {
    }
}

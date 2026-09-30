package com.weather.hazelcast.dto;

public record MemberInfo(String uuid, String address, boolean local, boolean liteMember, String version) {
}

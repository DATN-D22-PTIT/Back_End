package com.weather.hazelcast.service.impl;

import com.hazelcast.cluster.Member;
import com.hazelcast.config.EvictionConfig;
import com.hazelcast.config.MapConfig;
import com.hazelcast.core.DistributedObject;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.hazelcast.map.LocalMapStats;
import com.weather.commons.exception.AppException;
import com.weather.hazelcast.dto.response.CacheClearResponse;
import com.weather.hazelcast.dto.response.CacheHealthResponse;
import com.weather.hazelcast.dto.response.MapStatsResponse;
import com.weather.hazelcast.service.CacheAdminService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Đọc trạng thái cụm và thao tác trên các IMap.
 * Không bao giờ đọc value: value do service khác ghi, member có thể không có class để giải tuần tự.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CacheAdminServiceImpl implements CacheAdminService {

    private static final String DEFAULT_MAP_CONFIG = "default";
    private static final String MAP_SERVICE = "hz:impl:mapService";

    private final HazelcastInstance hazelcast;

    @Override
    public CacheHealthResponse health() {
        if (!hazelcast.getLifecycleService().isRunning()) {
            return new CacheHealthResponse("DOWN", null, hazelcast.getName(), null, 0, List.of());
        }
        List<CacheHealthResponse.MemberInfo> members = hazelcast.getCluster().getMembers().stream()
                .map(this::toMemberInfo)
                .toList();
        return new CacheHealthResponse(
                "UP",
                hazelcast.getConfig().getClusterName(),
                hazelcast.getName(),
                hazelcast.getCluster().getClusterState().name(),
                members.size(),
                members);
    }

    @Override
    public List<MapStatsResponse> listMaps() {
        Set<String> configured = configuredMapNames();
        Set<String> names = new TreeSet<>(configured);
        names.addAll(existingMapNames());
        return names.stream()
                .map(name -> toStats(name, configured.contains(name)))
                .toList();
    }

    @Override
    public CacheClearResponse clearMap(String name) {
        IMap<Object, Object> map = requireMap(name);
        int before = map.size();
        map.clear();
        log.info("Đã xóa toàn bộ map {} ({} entry)", name, before);
        return new CacheClearResponse(name, null, before);
    }

    @Override
    public CacheClearResponse evictKey(String name, String key) {
        IMap<Object, Object> map = requireMap(name);
        // evict() không trả về value nên không phải giải tuần tự dữ liệu.
        if (!map.evict(key)) {
            throw AppException.notFound("cache.key.notFound", key, name);
        }
        log.info("Đã xóa key {} khỏi map {}", key, name);
        return new CacheClearResponse(name, key, 1);
    }

    private IMap<Object, Object> requireMap(String name) {
        boolean known = configuredMapNames().contains(name) || existingMapNames().contains(name);
        if (!known) {
            throw AppException.notFound("cache.map.notFound", name);
        }
        return hazelcast.getMap(name);
    }

    private Set<String> configuredMapNames() {
        Set<String> names = new TreeSet<>(hazelcast.getConfig().getMapConfigs().keySet());
        names.remove(DEFAULT_MAP_CONFIG);
        return names;
    }

    private Set<String> existingMapNames() {
        Set<String> names = new TreeSet<>();
        for (DistributedObject obj : hazelcast.getDistributedObjects()) {
            if (MAP_SERVICE.equals(obj.getServiceName())) {
                names.add(obj.getName());
            }
        }
        return names;
    }

    private MapStatsResponse toStats(String name, boolean configured) {
        // findMapConfig không đăng ký thêm config mới vào instance (khác getMapConfig).
        MapConfig mc = hazelcast.getConfig().findMapConfig(name);
        EvictionConfig ev = mc.getEvictionConfig();
        IMap<Object, Object> map = hazelcast.getMap(name);
        LocalMapStats st = map.getLocalMapStats();
        return new MapStatsResponse(
                name,
                configured,
                map.size(),
                mc.getTimeToLiveSeconds(),
                mc.getMaxIdleSeconds(),
                ev.getEvictionPolicy().name(),
                ev.getMaxSizePolicy().name(),
                ev.getSize(),
                mc.getBackupCount(),
                st.getOwnedEntryCount(),
                st.getHits(),
                st.getGetOperationCount(),
                st.getPutOperationCount(),
                st.getRemoveOperationCount(),
                st.getOwnedEntryMemoryCost(),
                st.getBackupEntryMemoryCost(),
                st.getLastAccessTime(),
                st.getLastUpdateTime());
    }

    private CacheHealthResponse.MemberInfo toMemberInfo(Member m) {
        return new CacheHealthResponse.MemberInfo(
                m.getUuid().toString(),
                m.getAddress().toString(),
                m.localMember(),
                m.isLiteMember(),
                m.getVersion().toString());
    }
}

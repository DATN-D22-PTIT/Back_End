package com.weather.service1.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.map.IMap;
import com.weather.service1.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Cache 2 tầng: Hazelcast IMap (cụm "weather-twin") nếu kết nối được, luôn kèm bản sao trong bộ nhớ (LRU).
 * Giá trị lưu dạng chuỗi JSON để member không cần class của service1. Mọi lỗi Hazelcast chỉ ghi log,
 * sau lỗi thì bỏ qua cụm trong {@code app.cache.retry-after} để request không bị chậm.
 */
@Slf4j
@Component
public class GeoCache {

    public static final String MAP_WEATHER_CURRENT = "weather-current";
    public static final String MAP_SEARCH = "map-search";
    public static final String MAP_REVERSE = "geocode-reverse";
    public static final String MAP_BOUNDARIES = "boundaries";

    private final ObjectProvider<HazelcastInstance> hazelcast;
    private final ObjectMapper mapper;
    private final AppProperties.Cache props;
    private final Map<String, LocalEntry> local;
    private volatile long hazelcastBlockedUntil;

    public GeoCache(ObjectProvider<HazelcastInstance> hazelcast, ObjectMapper mapper, AppProperties props) {
        this.hazelcast = hazelcast;
        this.mapper = mapper;
        this.props = props.getCache();
        int max = Math.max(100, this.props.getLocalMaxEntries());
        this.local = new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, LocalEntry> eldest) {
                return size() > max;
            }
        };
    }

    /**
     * Lấy chuỗi từ Hazelcast, không có thì từ bộ nhớ. Nếu cụm đang hoạt động mà thiếu khóa (vd. member vừa khởi động lại)
     * thì bản trong bộ nhớ được ghi ngược lên cụm với TTL còn lại, để các instance khác dùng lại được ngay.
     */
    public Optional<String> get(String mapName, String key) {
        IMap<String, String> map = map(mapName);
        boolean clusterMiss = false;
        if (map != null) {
            try {
                String value = map.get(key);
                if (value != null) {
                    return Optional.of(value);
                }
                clusterMiss = true;
            } catch (RuntimeException e) {
                onHazelcastError("get", mapName, e);
            }
        }
        String localKey = mapName + '|' + key;
        LocalEntry entry;
        long now = System.currentTimeMillis();
        synchronized (local) {
            entry = local.get(localKey);
            if (entry == null) {
                return Optional.empty();
            }
            if (entry.expiresAt < now) {
                local.remove(localKey);
                return Optional.empty();
            }
        }
        if (clusterMiss) {
            writeBack(map, mapName, key, entry, now);
        }
        return Optional.of(entry.value);
    }

    private void writeBack(IMap<String, String> map, String mapName, String key, LocalEntry entry, long now) {
        try {
            if (entry.clusterDefaultTtl) {
                map.set(key, entry.value);
            } else {
                map.set(key, entry.value, Math.max(1, (entry.expiresAt - now) / 1000), TimeUnit.SECONDS);
            }
            log.debug("Ghi lại {}:{} từ bộ nhớ lên Hazelcast", mapName, key);
        } catch (RuntimeException e) {
            onHazelcastError("writeBack", mapName, e);
        }
    }

    /** Ghi vào cả Hazelcast và bộ nhớ. ttl null: dùng TTL mặc định của map trên cụm, bộ nhớ giữ 1 giờ. */
    public void put(String mapName, String key, String value, Duration ttl) {
        if (value == null) {
            return;
        }
        long ttlMillis = ttl == null ? Duration.ofHours(1).toMillis() : ttl.toMillis();
        synchronized (local) {
            local.put(mapName + '|' + key, new LocalEntry(value, System.currentTimeMillis() + ttlMillis, ttl == null));
        }
        IMap<String, String> map = map(mapName);
        if (map == null) {
            return;
        }
        try {
            if (ttl == null) {
                map.set(key, value);
            } else {
                map.set(key, value, Math.max(1, ttl.toSeconds()), TimeUnit.SECONDS);
            }
        } catch (RuntimeException e) {
            onHazelcastError("put", mapName, e);
        }
    }

    public <T> Optional<T> getJson(String mapName, String key, Class<T> type) {
        return get(mapName, key).flatMap(json -> {
            try {
                return Optional.of(mapper.readValue(json, type));
            } catch (JsonProcessingException | RuntimeException e) {
                log.debug("Bỏ qua cache hỏng {}:{}: {}", mapName, key, e.getMessage());
                return Optional.empty();
            }
        });
    }

    public void putJson(String mapName, String key, Object value, Duration ttl) {
        try {
            put(mapName, key, mapper.writeValueAsString(value), ttl);
        } catch (JsonProcessingException e) {
            log.warn("Không serialize được giá trị cache {}:{}: {}", mapName, key, e.getMessage());
        }
    }

    private IMap<String, String> map(String mapName) {
        if (!props.isHazelcastEnabled() || System.currentTimeMillis() < hazelcastBlockedUntil) {
            return null;
        }
        try {
            HazelcastInstance instance = hazelcast.getIfAvailable();
            if (instance == null || !instance.getLifecycleService().isRunning()) {
                return null;
            }
            return instance.getMap(mapName);
        } catch (RuntimeException e) {
            onHazelcastError("getMap", mapName, e);
            return null;
        }
    }

    private void onHazelcastError(String op, String mapName, RuntimeException e) {
        boolean firstFailure = System.currentTimeMillis() >= hazelcastBlockedUntil;
        hazelcastBlockedUntil = System.currentTimeMillis() + props.getRetryAfter().toMillis();
        if (firstFailure) {
            log.warn("Hazelcast {} {} lỗi, dùng cache bộ nhớ trong {}s: {}", op, mapName,
                    props.getRetryAfter().toSeconds(), e.toString());
        }
    }

    /** clusterDefaultTtl: khi ghi lại lên cụm thì dùng TTL mặc định của map trên member. */
    private record LocalEntry(String value, long expiresAt, boolean clusterDefaultTtl) {
    }
}

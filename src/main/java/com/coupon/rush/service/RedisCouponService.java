package com.coupon.rush.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class RedisCouponService {

    private final RedisTemplate<String, String> redisTemplate;
    private final DefaultRedisScript<Long> issueCouponScript;

    private final Cache<Long, Boolean> soldOutCache = Caffeine.newBuilder()
            .expireAfterWrite(10, TimeUnit.SECONDS)
            .maximumSize(1000)
            .build();

    public void initStock(Long eventId, int stock) {
        redisTemplate.opsForValue().set("coupon:stock:" + eventId, String.valueOf(stock));
        soldOutCache.invalidate(eventId);
    }

    public void clearSoldOutCache(Long eventId) {
        soldOutCache.invalidate(eventId);
    }

    public long issue(Long eventId, Long userId) {
        if (Boolean.TRUE.equals(soldOutCache.getIfPresent(eventId))) {
            return -1;
        }

        String hour = String.valueOf(LocalDateTime.now().getHour());

        List<String> keys = List.of(
                "coupon:stock:" + eventId,
                "coupon:issued:" + eventId,
                "coupon:count:" + eventId,
                "coupon:recent:" + eventId,
                "coupon:hourly:" + eventId,
                "coupon:queue:" + eventId
        );

        Long result = redisTemplate.execute(issueCouponScript, keys, String.valueOf(userId), hour);
        long code = result != null ? result : -99;

        if (code == -1) {
            soldOutCache.put(eventId, true);
        }

        return code;
    }
}

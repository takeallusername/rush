package com.coupon.rush.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class RedisCouponService {

    private final RedisTemplate<String, String> redisTemplate;
    private final DefaultRedisScript<Long> issueCouponScript;

    public void initStock(Long eventId, int stock) {
        redisTemplate.opsForValue().set("coupon:stock:" + eventId, String.valueOf(stock));
    }

    public long issue(Long eventId, Long userId) {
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
        return result != null ? result : -99;
    }
}

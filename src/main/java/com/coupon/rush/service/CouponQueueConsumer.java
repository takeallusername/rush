package com.coupon.rush.service;

import com.coupon.rush.repository.CouponIssueJdbcRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class CouponQueueConsumer {

    private final RedisTemplate<String, String> redisTemplate;
    private final CouponIssueJdbcRepository couponIssueJdbcRepository;

    @Scheduled(fixedDelay = 500)
    public void consume() {
        consumeQueue(1L);
    }

    public void consumeQueue(Long eventId) {
        String queueKey = "coupon:queue:" + eventId;
        List<Long> userIds = new ArrayList<>();

        while (true) {
            String userId = redisTemplate.opsForList().leftPop(queueKey);
            if (userId == null) break;

            userIds.add(Long.parseLong(userId));

            if (userIds.size() >= 100) {
                couponIssueJdbcRepository.batchInsert(eventId, userIds);
                log.info("배치 저장: {}건", userIds.size());
                userIds.clear();
            }
        }

        if (!userIds.isEmpty()) {
            couponIssueJdbcRepository.batchInsert(eventId, userIds);
            log.info("배치 저장: {}건", userIds.size());
        }
    }
}

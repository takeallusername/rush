package com.coupon.rush.service;

import com.coupon.rush.entity.CouponIssue;
import com.coupon.rush.repository.CouponIssueRepository;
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
    private final CouponIssueRepository couponIssueRepository;

    @Scheduled(fixedDelay = 500)
    public void consume() {
        consumeQueue(1L);
    }

    public void consumeQueue(Long eventId) {
        String queueKey = "coupon:queue:" + eventId;
        List<CouponIssue> batch = new ArrayList<>();

        while (true) {
            String userId = redisTemplate.opsForList().leftPop(queueKey);
            if (userId == null) break;

            batch.add(CouponIssue.builder()
                    .couponEventId(eventId)
                    .userId(Long.parseLong(userId))
                    .build());

            if (batch.size() >= 100) {
                couponIssueRepository.saveAll(batch);
                log.info("배치 저장: {}건", batch.size());
                batch.clear();
            }
        }

        if (!batch.isEmpty()) {
            couponIssueRepository.saveAll(batch);
            log.info("배치 저장: {}건", batch.size());
        }
    }
}


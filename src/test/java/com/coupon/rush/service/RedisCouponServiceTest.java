package com.coupon.rush.service;

import com.coupon.rush.entity.CouponEvent;
import com.coupon.rush.repository.CouponEventRepository;
import com.coupon.rush.repository.CouponIssueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class RedisCouponServiceTest {

    @Autowired
    private RedisCouponService redisCouponService;

    @Autowired
    private CouponService couponService;

    @Autowired
    private CouponEventRepository couponEventRepository;

    @Autowired
    private CouponIssueRepository couponIssueRepository;

    @Autowired
    private RedisTemplate<String, String> redisTemplate;

    @BeforeEach
    void cleanRedis() {
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();
    }

    @Test
    @DisplayName("Redis Lua vs DB 비관적 락 — TPS 비교")
    void redis_vs_db_tps() throws InterruptedException {
        int stock = 1000;
        int threadCount = 1000;

        // === DB 비관적 락 TPS ===
        CouponEvent dbEvent = couponEventRepository.save(
                CouponEvent.builder().name("DB TPS 측정").totalStock(stock).build()
        );

        long dbTps = measureDbTps(dbEvent.getId(), stock, threadCount);

        // === Redis Lua TPS ===
        Long redisEventId = 9999L;
        redisCouponService.initStock(redisEventId, stock);

        long redisTps = measureRedisTps(redisEventId, stock, threadCount);

        // Redis 발급 정확성 확인
        String remainStock = redisTemplate.opsForValue().get("coupon:stock:" + redisEventId);
        Long issuedCount = redisTemplate.opsForSet().size("coupon:issued:" + redisEventId);

        System.out.println("=== DB 비관적 락 vs Redis Lua ===");
        System.out.println("DB TPS: " + dbTps);
        System.out.println("Redis TPS: " + redisTps);
        System.out.println("Redis 향상 배율: " + (redisTps / Math.max(dbTps, 1)) + "배");
        System.out.println("Redis 남은 재고: " + remainStock);
        System.out.println("Redis 발급 수: " + issuedCount);

        assertThat(redisTps).isGreaterThan(dbTps);
    }

    private long measureDbTps(Long eventId, int stock, int threadCount) throws InterruptedException {
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger();

        long startTime = System.currentTimeMillis();

        for (int i = 0; i < threadCount; i++) {
            long userId = i;
            executor.submit(() -> {
                try {
                    couponService.issueWithLock(eventId, userId);
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    // ignore
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        executor.shutdown();

        long elapsed = System.currentTimeMillis() - startTime;
        return successCount.get() * 1000L / elapsed;
    }

    private long measureRedisTps(Long eventId, int stock, int threadCount) throws InterruptedException {
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger();

        long startTime = System.currentTimeMillis();

        for (int i = 0; i < threadCount; i++) {
            long userId = i;
            executor.submit(() -> {
                try {
                    long result = redisCouponService.issue(eventId, userId);
                    if (result == 1) successCount.incrementAndGet();
                } catch (Exception e) {
                    // ignore
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        executor.shutdown();

        long elapsed = System.currentTimeMillis() - startTime;
        return successCount.get() * 1000L / elapsed;
    }
}

package com.coupon.rush.service;

import com.coupon.rush.entity.CouponEvent;
import com.coupon.rush.entity.CouponIssue;
import com.coupon.rush.repository.CouponEventRepository;
import com.coupon.rush.repository.CouponIssueJdbcRepository;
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

    @Autowired
    private CouponIssueJdbcRepository couponIssueJdbcRepository;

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

    @Test
    @DisplayName("단일 Consumer 큐 소진 속도 측정")
    void single_consumer_drain_speed() throws InterruptedException {
        int stock = 10000;
        Long eventId = 7777L;
        redisCouponService.initStock(eventId, stock);

        ExecutorService executor = Executors.newFixedThreadPool(500);
        CountDownLatch latch = new CountDownLatch(stock);
        for (int i = 0; i < stock; i++) {
            long userId = i;
            executor.submit(() -> {
                try {
                    redisCouponService.issue(eventId, userId);
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        executor.shutdown();

        Long queueSize = redisTemplate.opsForList().size("coupon:queue:" + eventId);
        System.out.println("큐 적재 완료: " + queueSize + "건");

        // Consumer: JPA saveAll로 큐 소진
        long startTime = System.currentTimeMillis();

        java.util.ArrayList<CouponIssue> batch = new java.util.ArrayList<>();
        while (true) {
            String userId = redisTemplate.opsForList().leftPop("coupon:queue:" + eventId);
            if (userId == null) break;
            batch.add(CouponIssue.builder()
                    .couponEventId(eventId).userId(Long.parseLong(userId)).build());
            if (batch.size() >= 100) {
                couponIssueRepository.saveAll(batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) couponIssueRepository.saveAll(batch);

        long elapsed = System.currentTimeMillis() - startTime;

        long dbCount = couponIssueRepository.countByCouponEventId(eventId);

        System.out.println("=== 단일 Consumer 큐 소진 (JPA saveAll) ===");
        System.out.println("DB 저장: " + dbCount + "건");
        System.out.println("소요 시간: " + elapsed + "ms");
    }

    @Test
    @DisplayName("JDBC batch INSERT로 Consumer 큐 소진 속도 개선")
    void consumer_drain_with_jdbc_batch() throws InterruptedException {
        int stock = 10000;
        Long eventId = 8888L;
        redisCouponService.initStock(eventId, stock);

        ExecutorService executor = Executors.newFixedThreadPool(500);
        CountDownLatch latch = new CountDownLatch(stock);
        for (int i = 0; i < stock; i++) {
            long userId = i;
            executor.submit(() -> {
                try {
                    redisCouponService.issue(eventId, userId);
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        executor.shutdown();

        Long queueSize = redisTemplate.opsForList().size("coupon:queue:" + eventId);
        System.out.println("큐 적재 완료: " + queueSize + "건");

        // Consumer: JDBC batch INSERT로 큐 소진
        CouponQueueConsumer consumer = new CouponQueueConsumer(redisTemplate, couponIssueJdbcRepository);

        long startTime = System.currentTimeMillis();
        consumer.consumeQueue(eventId);
        long elapsed = System.currentTimeMillis() - startTime;

        long dbCount = couponIssueRepository.countByCouponEventId(eventId);

        System.out.println("=== 단일 Consumer 큐 소진 (JDBC batch INSERT) ===");
        System.out.println("DB 저장: " + dbCount + "건");
        System.out.println("소요 시간: " + elapsed + "ms");
    }

    @Test
    @DisplayName("품절 후에도 모든 요청이 Redis까지 간다")
    void sold_out_still_hits_redis() throws InterruptedException {
        // 재고 1000개 소진
        Long eventId = 4444L;
        redisCouponService.initStock(eventId, 1000);

        ExecutorService executor1 = Executors.newFixedThreadPool(500);
        CountDownLatch latch1 = new CountDownLatch(1000);
        for (int i = 0; i < 1000; i++) {
            long userId = i;
            executor1.submit(() -> {
                try { redisCouponService.issue(eventId, userId); }
                finally { latch1.countDown(); }
            });
        }
        latch1.await();
        executor1.shutdown();

        String remain = redisTemplate.opsForValue().get("coupon:stock:" + eventId);
        System.out.println("재고 소진 완료. 남은 재고: " + remain);

        // 캐시 비우고 품절 후 10,000건 추가 요청 → 전부 Redis까지 갔다 옴
        redisCouponService.clearSoldOutCache(eventId);

        int requestCount = 10000;
        ExecutorService executor2 = Executors.newFixedThreadPool(500);
        CountDownLatch latch2 = new CountDownLatch(requestCount);
        AtomicInteger rejectedCount = new AtomicInteger();

        long startTime = System.currentTimeMillis();

        for (int i = 0; i < requestCount; i++) {
            long userId = 10000 + i;
            executor2.submit(() -> {
                try {
                    redisCouponService.clearSoldOutCache(eventId);
                    long result = redisCouponService.issue(eventId, userId);
                    if (result == -1) rejectedCount.incrementAndGet();
                } finally {
                    latch2.countDown();
                }
            });
        }
        latch2.await();
        executor2.shutdown();

        long elapsed = System.currentTimeMillis() - startTime;

        System.out.println("=== 품절 후 요청 (Redis 직접 호출) ===");
        System.out.println("요청: " + requestCount + "건");
        System.out.println("거절: " + rejectedCount.get() + "건");
        System.out.println("소요 시간: " + elapsed + "ms");
        System.out.println("→ 전부 실패할 요청인데 Redis까지 갔다 옴");
    }

    @Test
    @DisplayName("Local Cache 적용 → 품절 후 Redis 안 가고 즉시 차단")
    void sold_out_with_local_cache() throws InterruptedException {
        // 재고 1000개 소진
        Long eventId = 3333L;
        redisCouponService.initStock(eventId, 1000);

        ExecutorService executor1 = Executors.newFixedThreadPool(500);
        CountDownLatch latch1 = new CountDownLatch(1000);
        for (int i = 0; i < 1000; i++) {
            long userId = i;
            executor1.submit(() -> {
                try { redisCouponService.issue(eventId, userId); }
                finally { latch1.countDown(); }
            });
        }
        latch1.await();
        executor1.shutdown();

        // 품절 캐시 세팅을 위해 한 번 더 호출
        redisCouponService.issue(eventId, 99999L);

        System.out.println("재고 소진 + Local Cache 품절 세팅 완료");

        // 품절 후 10,000건 추가 요청 → Local Cache에서 즉시 차단
        int requestCount = 10000;
        ExecutorService executor2 = Executors.newFixedThreadPool(500);
        CountDownLatch latch2 = new CountDownLatch(requestCount);
        AtomicInteger rejectedCount = new AtomicInteger();

        long startTime = System.currentTimeMillis();

        for (int i = 0; i < requestCount; i++) {
            long userId = 10000 + i;
            executor2.submit(() -> {
                try {
                    long result = redisCouponService.issue(eventId, userId);
                    if (result == -1) rejectedCount.incrementAndGet();
                } finally {
                    latch2.countDown();
                }
            });
        }
        latch2.await();
        executor2.shutdown();

        long elapsed = System.currentTimeMillis() - startTime;

        System.out.println("=== 품절 후 요청 (Local Cache 적용) ===");
        System.out.println("요청: " + requestCount + "건");
        System.out.println("거절: " + rejectedCount.get() + "건");
        System.out.println("소요 시간: " + elapsed + "ms");
        System.out.println("→ Redis 안 가고 JVM 메모리에서 즉시 차단");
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

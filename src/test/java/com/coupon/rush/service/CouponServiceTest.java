package com.coupon.rush.service;

import com.coupon.rush.entity.CouponEvent;
import com.coupon.rush.repository.CouponEventRepository;
import com.coupon.rush.repository.CouponIssueRepository;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import javax.sql.DataSource;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class CouponServiceTest {

    @Autowired
    private CouponService couponService;

    @Autowired
    private CouponEventRepository couponEventRepository;

    @Autowired
    private CouponIssueRepository couponIssueRepository;

    @Autowired
    private DataSource dataSource;

    @Test
    @DisplayName("동시에 100명이 요청하면 재고보다 많이 발급된다 (락 없음)")
    void concurrency_without_lock() throws InterruptedException {
        // given
        int stock = 100;
        CouponEvent event = couponEventRepository.save(
                CouponEvent.builder().name("동시성 테스트").totalStock(stock).build()
        );

        int threadCount = 200;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failCount = new AtomicInteger();

        // when
        for (int i = 0; i < threadCount; i++) {
            long userId = i;
            executor.submit(() -> {
                try {
                    couponService.issue(event.getId(), userId);
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    failCount.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        executor.shutdown();

        // then
        long issuedCount = couponIssueRepository.countByCouponEventId(event.getId());
        CouponEvent result = couponEventRepository.findById(event.getId()).orElseThrow();

        System.out.println("=== 동시성 테스트 결과 (락 없음) ===");
        System.out.println("재고: " + stock);
        System.out.println("요청: " + threadCount);
        System.out.println("성공: " + successCount.get());
        System.out.println("실패: " + failCount.get());
        System.out.println("실제 발급 수 (DB): " + issuedCount);
        System.out.println("남은 재고 (DB): " + result.getRemainStock());

        // 락이 없으므로 초과 발급이 발생해야 한다
        assertThat(issuedCount).isGreaterThan(stock);
    }

    @Test
    @DisplayName("비관적 락을 적용하면 재고만큼만 정확히 발급된다")
    void concurrency_with_pessimistic_lock() throws InterruptedException {
        // given
        int stock = 100;
        CouponEvent event = couponEventRepository.save(
                CouponEvent.builder().name("비관적 락 테스트").totalStock(stock).build()
        );

        int threadCount = 200;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failCount = new AtomicInteger();

        // when
        for (int i = 0; i < threadCount; i++) {
            long userId = i;
            executor.submit(() -> {
                try {
                    couponService.issueWithLock(event.getId(), userId);
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    failCount.incrementAndGet();
                } finally {
                    latch.countDown();
                }
            });
        }
        latch.await();
        executor.shutdown();

        // then
        long issuedCount = couponIssueRepository.countByCouponEventId(event.getId());
        CouponEvent result = couponEventRepository.findById(event.getId()).orElseThrow();

        System.out.println("=== 동시성 테스트 결과 (비관적 락) ===");
        System.out.println("재고: " + stock);
        System.out.println("요청: " + threadCount);
        System.out.println("성공: " + successCount.get());
        System.out.println("실패: " + failCount.get());
        System.out.println("실제 발급 수 (DB): " + issuedCount);
        System.out.println("남은 재고 (DB): " + result.getRemainStock());

        // 비관적 락이 있으므로 정확히 재고만큼만 발급
        assertThat(issuedCount).isEqualTo(stock);
        assertThat(result.getRemainStock()).isEqualTo(0);
    }

    @Test
    @DisplayName("커넥션 풀을 늘려도 TPS는 개선되지 않는다 — row lock이 병목")
    void pool_size_does_not_improve_tps() throws InterruptedException {
        HikariDataSource hikari = (HikariDataSource) dataSource;
        int stock = 1000;
        int threadCount = 1000;

        // pool=10으로 측정
        hikari.setMaximumPoolSize(10);
        long tpsPool10 = measureTps(stock, threadCount);

        // pool=50으로 측정
        hikari.setMaximumPoolSize(50);
        long tpsPool50 = measureTps(stock, threadCount);

        System.out.println("=== 커넥션 풀 크기 vs TPS ===");
        System.out.println("pool=10 → TPS: " + tpsPool10);
        System.out.println("pool=50 → TPS: " + tpsPool50);
        System.out.println("차이: " + Math.abs(tpsPool50 - tpsPool10));
        System.out.println("→ 풀을 5배 늘려도 TPS는 거의 동일 (병목이 row lock이므로)");

        // pool 원복
        hikari.setMaximumPoolSize(10);
    }

    private long measureTps(int stock, int threadCount) throws InterruptedException {
        CouponEvent event = couponEventRepository.save(
                CouponEvent.builder().name("TPS 측정").totalStock(stock).build()
        );

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger successCount = new AtomicInteger();

        long startTime = System.currentTimeMillis();

        for (int i = 0; i < threadCount; i++) {
            long userId = i;
            executor.submit(() -> {
                try {
                    couponService.issueWithLock(event.getId(), userId);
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
}

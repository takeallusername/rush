package com.coupon.rush.service;

import com.coupon.rush.entity.CouponEvent;
import com.coupon.rush.repository.CouponEventRepository;
import com.coupon.rush.repository.CouponIssueRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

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
}

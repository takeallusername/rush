package com.coupon.rush.service;

import com.coupon.rush.entity.CouponEvent;
import com.coupon.rush.entity.CouponIssue;
import com.coupon.rush.repository.CouponEventRepository;
import com.coupon.rush.repository.CouponIssueRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CouponService {

    private final CouponEventRepository couponEventRepository;
    private final CouponIssueRepository couponIssueRepository;

    @Transactional
    public CouponIssue issue(Long eventId, Long userId) {
        CouponEvent event = couponEventRepository.findById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("이벤트가 존재하지 않습니다"));

        if (event.getRemainStock() <= 0) {
            throw new IllegalStateException("쿠폰이 모두 소진되었습니다");
        }

        if (couponIssueRepository.existsByCouponEventIdAndUserId(eventId, userId)) {
            throw new IllegalStateException("이미 발급된 쿠폰입니다");
        }

        event.decreaseStock();

        CouponIssue issue = CouponIssue.builder()
                .couponEventId(eventId)
                .userId(userId)
                .build();

        return couponIssueRepository.save(issue);
    }

    @Transactional
    public CouponIssue issueWithLock(Long eventId, Long userId) {
        CouponEvent event = couponEventRepository.findByIdWithLock(eventId)
                .orElseThrow(() -> new IllegalArgumentException("이벤트가 존재하지 않습니다"));

        if (event.getRemainStock() <= 0) {
            throw new IllegalStateException("쿠폰이 모두 소진되었습니다");
        }

        if (couponIssueRepository.existsByCouponEventIdAndUserId(eventId, userId)) {
            throw new IllegalStateException("이미 발급된 쿠폰입니다");
        }

        event.decreaseStock();

        CouponIssue issue = CouponIssue.builder()
                .couponEventId(eventId)
                .userId(userId)
                .build();

        return couponIssueRepository.save(issue);
    }

    @Transactional
    public CouponEvent createEvent(String name, int totalStock) {
        CouponEvent event = CouponEvent.builder()
                .name(name)
                .totalStock(totalStock)
                .build();
        return couponEventRepository.save(event);
    }
}

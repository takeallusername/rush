package com.coupon.rush.repository;

import com.coupon.rush.entity.CouponIssue;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CouponIssueRepository extends JpaRepository<CouponIssue, Long> {

    boolean existsByCouponEventIdAndUserId(Long couponEventId, Long userId);

    long countByCouponEventId(Long couponEventId);
}

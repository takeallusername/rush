package com.coupon.rush.controller;

import com.coupon.rush.common.ApiResponse;
import com.coupon.rush.dto.CreateEventRequest;
import com.coupon.rush.dto.CreateEventResponse;
import com.coupon.rush.dto.IssueRequest;
import com.coupon.rush.dto.IssueResponse;
import com.coupon.rush.entity.CouponEvent;
import com.coupon.rush.entity.CouponIssue;
import com.coupon.rush.service.CouponService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/coupon-events")
@RequiredArgsConstructor
public class CouponController {

    private final CouponService couponService;

    @PostMapping
    public ResponseEntity<ApiResponse<CreateEventResponse>> createEvent(@RequestBody CreateEventRequest request) {
        CouponEvent event = couponService.createEvent(request.name(), request.totalStock());
        return ResponseEntity.ok(ApiResponse.ok(
                new CreateEventResponse(event.getId(), event.getName(), event.getTotalStock())
        ));
    }

    @PostMapping("/{eventId}/issues")
    public ResponseEntity<ApiResponse<IssueResponse>> issue(
            @PathVariable Long eventId,
            @RequestBody IssueRequest request) {

        CouponIssue issue = couponService.issue(eventId, request.userId());
        return ResponseEntity.ok(ApiResponse.ok(
                new IssueResponse(issue.getId(), issue.getCouponEventId(), issue.getUserId())
        ));
    }
}

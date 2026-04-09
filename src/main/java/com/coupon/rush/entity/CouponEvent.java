package com.coupon.rush.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "coupon_event")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CouponEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private int totalStock;

    @Column(nullable = false)
    private int remainStock;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Builder
    public CouponEvent(String name, int totalStock) {
        this.name = name;
        this.totalStock = totalStock;
        this.remainStock = totalStock;
        this.createdAt = LocalDateTime.now();
    }

    public void decreaseStock() {
        if (this.remainStock <= 0) {
            throw new IllegalStateException("쿠폰이 모두 소진되었습니다");
        }
        this.remainStock--;
    }
}

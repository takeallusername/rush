package com.coupon.rush.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class CouponIssueJdbcRepository {

    private final JdbcTemplate jdbcTemplate;

    public void batchInsert(Long eventId, List<Long> userIds) {
        String sql = "INSERT INTO coupon_issue (coupon_event_id, user_id, created_at) VALUES (?, ?, ?)";

        jdbcTemplate.batchUpdate(sql, userIds, userIds.size(), (PreparedStatement ps, Long userId) -> {
            ps.setLong(1, eventId);
            ps.setLong(2, userId);
            ps.setTimestamp(3, Timestamp.valueOf(LocalDateTime.now()));
        });
    }
}

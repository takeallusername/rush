-- 재고 확인
local stock = tonumber(redis.call('GET', KEYS[1]))
if stock == nil or stock <= 0 then
    return -1
end

-- 중복 발급 확인
if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then
    return -2
end

-- 재고 차감
redis.call('DECR', KEYS[1])

-- 발급 기록
redis.call('SADD', KEYS[2], ARGV[1])

-- 발급 카운트
redis.call('INCR', KEYS[3])

-- 최근 발급 목록 (최대 100건)
redis.call('LPUSH', KEYS[4], ARGV[1])
redis.call('LTRIM', KEYS[4], 0, 99)

-- 시간대별 통계
redis.call('HINCRBY', KEYS[5], ARGV[2], 1)

-- Write-Behind 큐에 적재
redis.call('RPUSH', KEYS[6], ARGV[1])

return 1

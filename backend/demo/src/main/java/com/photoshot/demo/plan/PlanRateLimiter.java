package com.photoshot.demo.plan;

import com.photoshot.demo.common.BizException;
import com.photoshot.demo.common.ErrorCodes;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** 文本规划的单用户滑动窗口限流，避免重复调用大模型。 */
@Component
public class PlanRateLimiter {

    private static final int LIMIT = 10;
    private static final long WINDOW_MS = 60_000L;

    private final ConcurrentMap<Long, Deque<Long>> windows = new ConcurrentHashMap<>();

    public void check(long userId) {
        long now = System.currentTimeMillis();
        Deque<Long> hits = windows.computeIfAbsent(userId, key -> new ArrayDeque<>());
        synchronized (hits) {
            while (!hits.isEmpty() && now - hits.peekFirst() >= WINDOW_MS) {
                hits.removeFirst();
            }
            if (hits.size() >= LIMIT) {
                throw BizException.of(ErrorCodes.PLAN_TOO_FREQUENT, "描述过于频繁，请一分钟后再试");
            }
            hits.addLast(now);
        }
        if (windows.size() > 512) {
            prune(now);
        }
    }

    private void prune(long now) {
        windows.forEach((id, hits) -> {
            synchronized (hits) {
                while (!hits.isEmpty() && now - hits.peekFirst() >= WINDOW_MS) {
                    hits.removeFirst();
                }
                if (hits.isEmpty()) {
                    windows.remove(id, hits);
                }
            }
        });
    }
}

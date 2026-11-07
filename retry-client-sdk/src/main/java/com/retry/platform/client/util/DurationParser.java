package com.retry.platform.client.util;

import java.util.concurrent.ThreadLocalRandom;

/**
 * 退避时长解析与随机抖动（Jitter）计算工具类。
 *
 * <p>支持两种格式（100% 向后兼容）：
 * <ul>
 *   <li><b>纯数字（默认单位：分钟）</b>：如 {@code "1,3,5"} → 60000ms, 180000ms, 300000ms</li>
 *   <li><b>带时间单位后缀</b>：支持 {@code ms}（毫秒）、{@code s}（秒）、{@code m}（分钟）、{@code h}（小时），
 *       如 {@code "500ms,5s,30s,2m,1h"}</li>
 * </ul>
 */
public final class DurationParser {

    private DurationParser() {
    }

    /**
     * 解析单个退避时间片段为毫秒数。
     *
     * @param token        时间片段字符串，如 "5", "10s", "500ms", "2m", "1h"
     * @param fallbackMs   解析失败时的回退毫秒数
     * @return 解析后的毫秒数（>= 0）
     */
    public static long parseDurationMs(String token, long fallbackMs) {
        if (token == null) {
            return fallbackMs;
        }
        String trimmed = token.trim().toLowerCase();
        if (trimmed.isEmpty()) {
            return fallbackMs;
        }

        try {
            if (trimmed.endsWith("ms")) {
                long val = Long.parseLong(trimmed.substring(0, trimmed.length() - 2).trim());
                return Math.max(0L, val);
            } else if (trimmed.endsWith("s")) {
                long val = Long.parseLong(trimmed.substring(0, trimmed.length() - 1).trim());
                return Math.max(0L, val * 1_000L);
            } else if (trimmed.endsWith("m")) {
                long val = Long.parseLong(trimmed.substring(0, trimmed.length() - 1).trim());
                return Math.max(0L, val * 60_000L);
            } else if (trimmed.endsWith("h")) {
                long val = Long.parseLong(trimmed.substring(0, trimmed.length() - 1).trim());
                return Math.max(0L, val * 3_600_000L);
            } else {
                // 纯数字：向后兼容，单位为分钟
                long minutes = Long.parseLong(trimmed);
                if (minutes < 0) {
                    return fallbackMs;
                }
                return minutes * 60_000L;
            }
        } catch (NumberFormatException e) {
            return fallbackMs;
        }
    }

    /**
     * 对基准延迟时间施加对称随机抖动（Jitter），防止下游恢复瞬间的“重试惊群效应（Thundering Herd）”。
     *
     * <p>公式：{@code actualDelay = baseDelay * (1 + Uniform(-jitterFactor, +jitterFactor))}
     *
     * @param baseDelayMs  基准延迟毫秒数
     * @param jitterFactor 抖动系数（范围 0.0 ~ 0.9，0 或负数表示不启用抖动）
     * @param minFloorMs   最小保底延迟毫秒数（如 200ms）
     * @return 施加抖动后的延迟毫秒数
     */
    public static long applyJitter(long baseDelayMs, Double jitterFactor, long minFloorMs) {
        long floored = Math.max(minFloorMs, baseDelayMs);
        if (jitterFactor == null || jitterFactor <= 0.0d || Double.isNaN(jitterFactor)) {
            return floored;
        }
        double clampedFactor = Math.min(0.9d, jitterFactor);
        double delta = ThreadLocalRandom.current().nextDouble(-clampedFactor, clampedFactor);
        long jittered = Math.round(floored * (1.0d + delta));
        return Math.max(minFloorMs, jittered);
    }
}

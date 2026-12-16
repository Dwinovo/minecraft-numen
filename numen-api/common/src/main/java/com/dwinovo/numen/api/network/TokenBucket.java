package com.dwinovo.numen.api.network;

import java.util.function.LongSupplier;

/**
 * 令牌桶,按字节记:满是 {@code burst} 字节,之后每秒回 {@code bytesPerSecond}。服务端按它拦上行({@link UplinkBudget}),
 * 客户端按它排着发({@link UplinkLane}):同一套回填的算术,一处。
 *
 * <p>线程:每个方法自己串行;时钟由使用方给,单测用假的。
 */
public final class TokenBucket {

    private final long burst;
    private final long bytesPerSecond;
    private final LongSupplier nanos;
    private double tokens;
    private long lastNanos;

    public TokenBucket(long burst, long bytesPerSecond, LongSupplier nanos) {
        this.burst = burst;
        this.bytesPerSecond = bytesPerSecond;
        this.nanos = nanos;
        this.tokens = burst;
        this.lastNanos = nanos.getAsLong();
    }

    /** 再花 {@code bytes} 字节,够不够。够就扣掉并返回 true;不够什么也不扣,返回 false。 */
    public synchronized boolean admit(int bytes) {
        refill();
        if (tokens < bytes) {
            return false;
        }
        tokens -= bytes;
        return true;
    }

    /**
     * 先把 {@code bytes} 字节记在账上,返回要等多少纳秒再发才不超过持续的带宽:桶里够就是 0,不够就欠着,欠的那部分按回填的速度还。
     * 后面的人排在欠账之后,所以连着预订的几份是依次排开的,不会一起涌出去。
     */
    public synchronized long reserve(int bytes) {
        refill();
        tokens -= bytes;
        return tokens >= 0 ? 0 : (long) Math.ceil(-tokens / bytesPerSecond * 1e9);
    }

    /** 桶回到满的,欠账一笔勾销(连接换了)。 */
    public synchronized void refillFully() {
        tokens = burst;
        lastNanos = nanos.getAsLong();
    }

    private void refill() {
        long now = nanos.getAsLong();
        tokens = Math.min(burst, tokens + (now - lastNanos) / 1e9 * bytesPerSecond);
        lastNanos = now;
    }
}

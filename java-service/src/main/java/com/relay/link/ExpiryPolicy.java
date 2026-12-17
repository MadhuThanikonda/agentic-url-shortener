package com.relay.link;
/** V2 capability: explicit, opt-in expiration. */
public final class ExpiryPolicy {
    private ExpiryPolicy() {}
    public static boolean enabled() { return true; }
    public static Long expiration(long now, Long seconds) {
        if (seconds == null) return null;
        if (seconds < 1 || seconds > 31_536_000) throw new IllegalArgumentException("TTL must be between 1 second and 365 days");
        return Math.addExact(now, seconds);
    }
}

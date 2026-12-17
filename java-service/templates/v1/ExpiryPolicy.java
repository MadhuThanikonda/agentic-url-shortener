package com.relay.link;
/** V1 capability: existing links never expire; schema reserves nullable expiry. */
public final class ExpiryPolicy {
    private ExpiryPolicy() {}
    public static boolean enabled() { return false; }
    public static Long expiration(long now, Long seconds) {
        if (seconds != null) throw new IllegalArgumentException("Expiration is not enabled in this release");
        return null;
    }
}

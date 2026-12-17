package com.relay.link;
public record Link(String code, String destination, long createdAt, Long expiresAt, long clicks) {}

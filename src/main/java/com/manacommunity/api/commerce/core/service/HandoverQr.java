package com.manacommunity.api.commerce.core.service;

import java.util.UUID;

public final class HandoverQr {
    private HandoverQr() {}

    public static String newToken() {
        return "QR-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(java.util.Locale.ROOT);
    }
}

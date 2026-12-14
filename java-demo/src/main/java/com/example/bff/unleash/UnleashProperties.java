package com.example.bff.unleash;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings under {@code unleash.*} in application.yml. */
@ConfigurationProperties(prefix = "unleash")
public record UnleashProperties(
        String appName,
        String url,
        String clientToken,
        String environment,
        String bootstrapFile,
        String backupFile,
        long fetchIntervalSeconds) {

    public boolean offline() {
        return isBlank(url) || isBlank(clientToken);
    }

    /** The SDK wants the API root: the instance base URL plus /api. */
    public String apiUrl() {
        String u = url.trim().replaceAll("/+$", "");
        return u.endsWith("/api") ? u : u + "/api";
    }

    static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}

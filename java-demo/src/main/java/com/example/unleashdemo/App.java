package com.example.unleashdemo;

import io.getunleash.DefaultUnleash;
import io.getunleash.Unleash;
import io.getunleash.UnleashContext;
import io.getunleash.UnleashException;
import io.getunleash.event.ClientFeaturesResponse;
import io.getunleash.event.UnleashSubscriber;
import io.getunleash.repository.ToggleBootstrapFileProvider;
import io.getunleash.util.UnleashConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Prints whether a flag is on, every 2 seconds, and where the answer came from.
 *
 * <p>Startup: the SDK has no local backup yet, so it loads the bootstrap file, which ships inside
 * this jar and is kept current by the Unleash-to-GitHub sync PRs. The app answers correctly at once,
 * even when Unleash is unreachable. Once the SDK reaches Unleash, live state takes over.
 *
 * <p>Environment variables:
 *
 * <ul>
 *   <li>UNLEASH_URL: instance base URL, e.g. https://eu.app.getunleash.io/abcd1234 (empty = offline)
 *   <li>UNLEASH_CLIENT_TOKEN: backend (client) API token for the environment (empty = offline)
 *   <li>UNLEASH_ENVIRONMENT: default development; picks classpath:bootstrap/&lt;env&gt;.json
 *   <li>UNLEASH_BOOTSTRAP_FILE: override the bootstrap location (classpath: or a file path)
 *   <li>FLAG: flag to watch, default pensiongap
 *   <li>RUN_SECONDS: stop after this many seconds, default 0 = run until Ctrl+C
 *   <li>EXPECT: true or false; exit with status 1 if the first answer differs (used by CI)
 * </ul>
 */
public final class App {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    public static void main(String[] args) throws Exception {
        String url = env("UNLEASH_URL", "").replaceAll("/+$", "");
        String token = env("UNLEASH_CLIENT_TOKEN", "");
        String environment = env("UNLEASH_ENVIRONMENT", "development");
        String flag = env("FLAG", "pensiongap");
        int runSeconds = Integer.parseInt(env("RUN_SECONDS", "0"));
        String expect = env("EXPECT", "");
        String bootstrap = env("UNLEASH_BOOTSTRAP_FILE", "classpath:bootstrap/" + environment + ".json");
        boolean offline = url.isEmpty() || token.isEmpty();

        // The SDK prefers its own backup file over the bootstrap file. A fresh backup path per run
        // makes every start a cold start, so the demo always shows the bootstrap at work.
        Path backup = Files.createTempFile("unleash-demo-backup-", ".json");
        Files.delete(backup);
        backup.toFile().deleteOnExit();

        AtomicReference<String> source = new AtomicReference<>("bootstrap file " + bootstrap);
        UnleashSubscriber subscriber =
                new UnleashSubscriber() {
                    @Override
                    public void togglesFetched(ClientFeaturesResponse response) {
                        if (response.getStatus() == ClientFeaturesResponse.Status.CHANGED) {
                            if (!source.getAndSet("Unleash server (live)").startsWith("Unleash")) {
                                log("Connected to Unleash: live flag state replaces the bootstrap");
                            } else {
                                log("Flag state changed in Unleash");
                            }
                        }
                    }

                    @Override
                    public void onError(UnleashException e) {
                        log("Unleash unreachable, still answering from " + source.get() + ": " + e.getMessage());
                    }
                };

        UnleashConfig.Builder config =
                UnleashConfig.builder()
                        .appName("unleash-java-demo")
                        .instanceId("demo-" + ProcessHandle.current().pid())
                        .environment(environment)
                        .backupFile(backup.toString())
                        .toggleBootstrapProvider(new ToggleBootstrapFileProvider(bootstrap))
                        .fetchTogglesInterval(5)
                        .subscriber(subscriber);
        if (offline) {
            log("Offline mode (UNLEASH_URL or UNLEASH_CLIENT_TOKEN not set): bootstrap file only");
            config.unleashAPI("http://localhost:4242/api").disablePolling().disableMetrics();
        } else {
            config.unleashAPI(url.endsWith("/api") ? url : url + "/api").apiKey(token);
        }

        Unleash unleash = new DefaultUnleash(config.build());
        UnleashContext context = UnleashContext.builder().userId("demo-user").build();
        Runtime.getRuntime().addShutdownHook(new Thread(unleash::shutdown));

        long stopAt = runSeconds > 0 ? System.currentTimeMillis() + runSeconds * 1000L : Long.MAX_VALUE;
        Boolean last = null;
        boolean first = true;
        while (System.currentTimeMillis() < stopAt) {
            boolean on = unleash.isEnabled(flag, context, false);
            if (first && !expect.isEmpty() && on != Boolean.parseBoolean(expect)) {
                log(String.format("FAIL: %s is %s, expected %s", flag, on ? "ON" : "OFF", expect));
                System.exit(1);
            }
            first = false;
            String change = last != null && last != on ? "   <-- changed" : "";
            log(String.format("%s = %-3s  from %s%s", flag, on ? "ON" : "OFF", source.get(), change));
            last = on;
            Thread.sleep(2000);
        }
        unleash.shutdown();
        System.exit(0);
    }

    private static String env(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v.trim();
    }

    private static void log(String message) {
        System.out.println(LocalTime.now().format(TIME) + "  " + message);
    }
}

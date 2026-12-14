package com.example.bff.unleash;

import io.getunleash.DefaultUnleash;
import io.getunleash.Unleash;
import io.getunleash.UnleashException;
import io.getunleash.event.ClientFeaturesResponse;
import io.getunleash.event.UnleashSubscriber;
import io.getunleash.repository.ToggleBootstrapFileProvider;
import io.getunleash.util.UnleashConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * One shared Unleash client for the whole app (the SDK expects a singleton).
 *
 * <p>Startup order: the SDK's own backup file first, then the bootstrap file shipped in the jar,
 * then live state from Unleash once it is reachable. With the bootstrap, the very first request
 * after a cold start already gets the right answer, even if Unleash is down.
 */
@Configuration
public class UnleashConfiguration {
    private static final Logger log = LoggerFactory.getLogger(UnleashConfiguration.class);

    @Bean
    public FlagSource flagSource(UnleashProperties props) {
        return new FlagSource("bootstrap file " + props.bootstrapFile());
    }

    @Bean(destroyMethod = "shutdown")
    public Unleash unleash(UnleashProperties props, FlagSource source) throws IOException {
        UnleashConfig.Builder config =
                UnleashConfig.builder()
                        .appName(props.appName())
                        .instanceId(props.appName() + "-" + ProcessHandle.current().pid())
                        .environment(props.environment())
                        .backupFile(backupFile(props))
                        .toggleBootstrapProvider(new ToggleBootstrapFileProvider(props.bootstrapFile()))
                        .fetchTogglesInterval(props.fetchIntervalSeconds())
                        .subscriber(subscriber(source));

        if (props.offline()) {
            log.warn("Unleash offline mode (UNLEASH_URL or UNLEASH_CLIENT_TOKEN not set): answering from {} only",
                    props.bootstrapFile());
            config.unleashAPI("http://localhost:4242/api").disablePolling().disableMetrics();
        } else {
            config.unleashAPI(props.apiUrl()).apiKey(props.clientToken());
        }
        return new DefaultUnleash(config.build());
    }

    private static String backupFile(UnleashProperties props) throws IOException {
        if (!UnleashProperties.isBlank(props.backupFile())) {
            return props.backupFile();
        }
        Path p = Files.createTempFile("unleash-bff-backup-", ".json");
        Files.delete(p); // no backup yet = cold start, so the bootstrap is used
        p.toFile().deleteOnExit();
        return p.toString();
    }

    private static UnleashSubscriber subscriber(FlagSource source) {
        return new UnleashSubscriber() {
            @Override
            public void togglesFetched(ClientFeaturesResponse response) {
                if (response.getStatus() == ClientFeaturesResponse.Status.CHANGED) {
                    boolean wasLive = source.markLive();
                    log.info(wasLive ? "Flag state changed in Unleash"
                            : "Connected to Unleash: live flag state replaces the bootstrap");
                }
            }

            @Override
            public void onError(UnleashException e) {
                log.warn("Unleash unreachable, still answering from {}: {}", source.get(), e.getMessage());
            }
        };
    }
}

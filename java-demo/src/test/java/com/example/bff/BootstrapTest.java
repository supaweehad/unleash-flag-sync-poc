package com.example.bff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.ResponseEntity;

/**
 * Starts the app offline (no Unleash URL or token) and checks it answers from the bootstrap file
 * alone, with exactly the state the sync recorded in git.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"unleash.url=", "unleash.client-token=", "unleash.environment=development"})
class BootstrapTest {

    @Autowired TestRestTemplate http;

    @Test
    @SuppressWarnings("unchecked")
    void answersFromBootstrapWhenUnleashIsUnreachable() throws Exception {
        Boolean expected = bootstrapState("development", "pensiongap");
        assumeTrue(expected != null, "bootstrap/development.json not generated yet");

        Map<String, Object> flag = http.getForObject("/api/flags/pensiongap", Map.class);
        assertThat(flag.get("known")).isEqualTo(true);
        assertThat(flag.get("enabled")).isEqualTo(expected);
        assertThat((String) flag.get("source")).startsWith("bootstrap file");

        ResponseEntity<Map> endpoint = http.getForEntity("/api/pension-gap", Map.class);
        assertThat(endpoint.getStatusCode().value()).isEqualTo(expected ? 200 : 404);
    }

    private static Boolean bootstrapState(String environment, String flag) throws Exception {
        try (InputStream in = BootstrapTest.class.getResourceAsStream("/bootstrap/" + environment + ".json")) {
            if (in == null) {
                return null;
            }
            for (JsonNode f : new ObjectMapper().readTree(in).path("features")) {
                if (flag.equals(f.path("name").asText())) {
                    return f.path("enabled").asBoolean();
                }
            }
            return null;
        }
    }
}

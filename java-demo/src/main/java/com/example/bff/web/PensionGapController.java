package com.example.bff.web;

import io.getunleash.Unleash;
import io.getunleash.UnleashContext;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A bff endpoint behind the {@code pensiongap} flag: served when the flag is on for this user,
 * 404 when it is off. The response body is a placeholder for the real pension gap logic.
 */
@RestController
@RequestMapping("/api/pension-gap")
public class PensionGapController {
    static final String FLAG = "pensiongap";
    private final Unleash unleash;

    public PensionGapController(Unleash unleash) {
        this.unleash = unleash;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> pensionGap(
            @RequestHeader(name = "X-User-Id", required = false) String userId) {
        UnleashContext context = UnleashContext.builder().userId(userId == null ? "anonymous" : userId).build();

        if (!unleash.isEnabled(FLAG, context, false)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("feature", FLAG, "enabled", false, "message", "Pension gap is not available"));
        }
        return ResponseEntity.ok(Map.of("feature", FLAG, "enabled", true, "message", "Pension gap is available"));
    }
}

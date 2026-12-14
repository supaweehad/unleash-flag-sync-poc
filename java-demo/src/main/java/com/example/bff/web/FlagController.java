package com.example.bff.web;

import com.example.bff.unleash.FlagSource;
import com.example.bff.unleash.UnleashProperties;
import io.getunleash.Unleash;
import io.getunleash.UnleashContext;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Demo/diagnostics: a flag's state for a user, and whether it came from the bootstrap or live. */
@RestController
@RequestMapping("/api/flags")
public class FlagController {
    private final Unleash unleash;
    private final FlagSource source;
    private final UnleashProperties props;

    public FlagController(Unleash unleash, FlagSource source, UnleashProperties props) {
        this.unleash = unleash;
        this.source = source;
        this.props = props;
    }

    @GetMapping("/{name}")
    public Map<String, Object> flag(
            @PathVariable String name, @RequestHeader(name = "X-User-Id", required = false) String userId) {
        UnleashContext context = UnleashContext.builder().userId(userId == null ? "anonymous" : userId).build();
        boolean withFalse = unleash.isEnabled(name, context, false);
        boolean withTrue = unleash.isEnabled(name, context, true);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("flag", name);
        out.put("enabled", withFalse);
        // Different answers for the two fallbacks mean the SDK has no state for this flag at all.
        out.put("known", withFalse == withTrue);
        out.put("environment", props.environment());
        out.put("source", source.get());
        return out;
    }
}

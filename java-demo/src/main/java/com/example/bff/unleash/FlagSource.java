package com.example.bff.unleash;

import java.util.concurrent.atomic.AtomicReference;

/** Where the current flag state came from: the bootstrap file, or live from Unleash. For the demo. */
public class FlagSource {
    static final String LIVE = "Unleash server (live)";
    private final AtomicReference<String> current;

    public FlagSource(String initial) {
        this.current = new AtomicReference<>(initial);
    }

    public String get() {
        return current.get();
    }

    /** Returns true if it was already live. */
    boolean markLive() {
        return LIVE.equals(current.getAndSet(LIVE));
    }
}

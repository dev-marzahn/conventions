package dev.marzahn.conventions.testing;

import java.time.Duration;
import java.util.Locale;

public final class FastTestOverLimit extends AssertionError {
    private static final long serialVersionUID = 1L;

    FastTestOverLimit(Duration took, Duration limit) {
        super(
            "Took " + inSeconds(took) + ", over the limit of " + inSeconds(limit) + " for this fast test. "
                + "Make it faster, raise its own limit with @TimeLimit(seconds = ...) from "
                + TimeLimit.class.getPackageName() + " on the test or its class, "
                + "or move it to the heavy tier with @Tag(\"heavy\")."
        );
    }

    private static String inSeconds(Duration duration) {
        return String.format(Locale.ROOT, "%.1f s", duration.toMillis() / 1000.0);
    }
}

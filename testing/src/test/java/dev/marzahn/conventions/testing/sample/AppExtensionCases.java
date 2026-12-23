package dev.marzahn.conventions.testing.sample;

import dev.marzahn.conventions.testing.TimeLimit;
import org.junit.jupiter.api.Test;

class AppExtensionCases {
    @Test
    void overLimit() {
    }

    @TimeLimit(seconds = 60)
    @Test
    void needsTheAppExtension(String resolved) {
    }
}

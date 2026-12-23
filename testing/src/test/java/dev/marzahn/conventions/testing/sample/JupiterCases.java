package dev.marzahn.conventions.testing.sample;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JupiterCases extends InheritedJupiterCases {
    @Test
    void plain() {
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2})
    void parameterized(int value) {
    }

    @Nested
    class Group {
        @Test
        void nested() {
        }
    }
}

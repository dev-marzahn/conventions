package dev.marzahn.conventions.testing.sample;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

abstract class InheritedJupiterCases {
    @Test
    void inherited() {
    }

    @Nested
    class InheritedGroup {
        @Test
        void inheritedNested() {
        }
    }
}

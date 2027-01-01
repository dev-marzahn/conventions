package dev.marzahn.conventions.testing.sample;

import dev.marzahn.conventions.testing.TimeLimit;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class TieredCases {
    @Test
    void fast() {
    }

    @Tag("heavy")
    @TimeLimit(seconds = 0)
    @Test
    void heavy() {
    }

    @Tag("heavy")
    @Nested
    class HeavyGroup {
        @Test
        void inHeavyClass() {
        }
    }
}

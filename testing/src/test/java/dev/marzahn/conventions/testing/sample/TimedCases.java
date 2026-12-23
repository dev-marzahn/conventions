package dev.marzahn.conventions.testing.sample;

import dev.marzahn.conventions.testing.TimeLimit;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class TimedCases {
    @Test
    void sharedLimit() {
    }

    @TimeLimit(seconds = 60)
    @Test
    void raisedOnTheTest() {
    }

    @TimeLimit(seconds = 60)
    @Nested
    class Raised {
        @Test
        void raisedOnTheClass() {
        }

        @TimeLimit(seconds = 0)
        @Test
        void loweredOnTheTest() {
        }

        @Nested
        class Inner {
            @Test
            void raisedOnTheOuterClass() {
            }
        }
    }
}

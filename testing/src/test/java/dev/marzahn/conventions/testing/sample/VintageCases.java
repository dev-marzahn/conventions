package dev.marzahn.conventions.testing.sample;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameter;
import org.junit.runners.Parameterized.Parameters;

public class VintageCases extends InheritedVintageCases {
    public static class Group {
        @Test
        public void nested() {
        }
    }

    @RunWith(Parameterized.class)
    public static class ParameterizedGroup {
        @Parameter
        public int value;

        @Parameters
        public static Object[] values() {
            return new Object[] {1, 2};
        }

        @Test
        public void parameterized() {
        }
    }
}

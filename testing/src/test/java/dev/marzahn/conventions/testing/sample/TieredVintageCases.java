package dev.marzahn.conventions.testing.sample;

import dev.marzahn.conventions.testing.Heavy;
import org.junit.Test;
import org.junit.experimental.categories.Category;

public class TieredVintageCases {
    @Test
    public void fast() {
    }

    @Category(Heavy.class)
    @Test
    public void heavy() {
    }
}

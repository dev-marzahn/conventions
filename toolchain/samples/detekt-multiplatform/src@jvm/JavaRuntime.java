package dev.marzahn.conventions.samples.detekt;

public final class JavaRuntime {
    public static final int OLDEST = 17;

    private JavaRuntime() {
    }

    public static int feature() {
        return Runtime.version().feature();
    }
}

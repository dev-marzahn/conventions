package dev.marzahn.conventions.testing;

import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;

public final class FastTestLimit implements BeforeEachCallback, AfterEachCallback {
    private static final String LIMIT_PROPERTY = "conventions.fastTestLimitSeconds";
    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(FastTestLimit.class);
    private static final String STARTED_AT = "startedAt";

    private final Optional<Duration> limitOfTheRun = ofTheRun();

    static Optional<Duration> ofTheRun() {
        return Optional.ofNullable(Long.getLong(LIMIT_PROPERTY)).map(Duration::ofSeconds);
    }

    @Override
    public void beforeEach(ExtensionContext test) {
        test.getStore(NAMESPACE).put(STARTED_AT, System.nanoTime());
    }

    @Override
    public void afterEach(ExtensionContext test) {
        limitOfTheRun.ifPresent(limit -> failIfOver(ownLimitOf(test).orElse(limit), test));
    }

    private static void failIfOver(Duration limit, ExtensionContext test) {
        long startedAt = test.getStore(NAMESPACE).get(STARTED_AT, long.class);
        Duration took = Duration.ofNanos(System.nanoTime() - startedAt);
        if (took.compareTo(limit) > 0) {
            throw new FastTestOverLimit(took, limit);
        }
    }

    private static Optional<Duration> ownLimitOf(ExtensionContext test) {
        return AnnotationSupport.findAnnotation(test.getRequiredTestMethod(), TimeLimit.class)
            .or(() -> AnnotationSupport.findAnnotation(
                test.getRequiredTestClass(),
                TimeLimit.class,
                test.getEnclosingTestClasses()
            ))
            .map(own -> Duration.ofSeconds(own.seconds()));
    }
}

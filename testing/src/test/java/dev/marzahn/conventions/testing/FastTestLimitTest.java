package dev.marzahn.conventions.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherFactory;

class FastTestLimitTest {
    private static final String LIMIT_PROPERTY = "conventions.fastTestLimitSeconds";
    private static final String AUTODETECTION_ENABLED = "junit.jupiter.extensions.autodetection.enabled";
    private static final String AUTODETECTION_INCLUDE = "junit.jupiter.extensions.autodetection.include";
    private static final String SAMPLES = "dev.marzahn.conventions.testing.sample.";

    @AfterEach
    void clearProperties() {
        List.of(LIMIT_PROPERTY, AUTODETECTION_ENABLED, AUTODETECTION_INCLUDE).forEach(System::clearProperty);
    }

    @Test
    void aTestOverItsLimitFailsUnlessItOrItsClassRaisesTheLimit() {
        System.setProperty(LIMIT_PROPERTY, "0");

        assertEquals(Set.of("sharedLimit", "loweredOnTheTest"), run("TimedCases").failureByMethod.keySet());
    }

    @Test
    void theFailureNamesTheLimitHowToRaiseItAndTheHeavyTier() {
        System.setProperty(LIMIT_PROPERTY, "0");

        Throwable failure = run("TimedCases").failureByMethod.get("sharedLimit");

        String message = assertInstanceOf(FastTestOverLimit.class, failure).getMessage();
        List.of("limit of 0.0 s", "@TimeLimit(seconds = ...)", "@Tag(\"heavy\")")
            .forEach(part -> assertTrue(message.contains(part), message));
    }

    @Test
    void aRunWithoutALimitFailsNoTest() {
        System.setProperty(AUTODETECTION_ENABLED, "true");

        assertEquals(Set.of(), run("TimedCases").failureByMethod.keySet());
    }

    @Test
    void aJUnit4TestHasNoLimit() {
        System.setProperty(LIMIT_PROPERTY, "0");

        Outcomes outcomes = run("VintageCases");

        assertEquals(Set.of("inherited"), outcomes.passedMethods);
        assertEquals(Set.of(), outcomes.failureByMethod.keySet());
    }

    @Test
    void theLimitAppliesBesideTheExtensionsTheAppIncludes() {
        System.setProperty(LIMIT_PROPERTY, "0");
        System.setProperty(AUTODETECTION_ENABLED, "true");
        System.setProperty(AUTODETECTION_INCLUDE, SAMPLES + "*");

        assertOnlyOverLimitFails(run("AppExtensionCases"));
    }

    @Test
    void theLimitAppliesBesideEveryExtensionOfAnAppThatNamesNone() {
        System.setProperty(LIMIT_PROPERTY, "0");
        System.setProperty(AUTODETECTION_ENABLED, "true");

        assertOnlyOverLimitFails(run("AppExtensionCases"));
    }

    @Test
    void theLimitTurnsOnNoExtensionOfAnAppThatDetectsNone() {
        System.setProperty(LIMIT_PROPERTY, "0");

        assertEquals(Set.of("overLimit", "needsTheAppExtension"), run("AppExtensionCases").failureByMethod.keySet());
    }

    private static void assertOnlyOverLimitFails(Outcomes outcomes) {
        assertEquals(Set.of("needsTheAppExtension"), outcomes.passedMethods);
        assertInstanceOf(FastTestOverLimit.class, outcomes.failureByMethod.get("overLimit"));
    }

    private static Outcomes run(String sampleClass) {
        Outcomes outcomes = new Outcomes();
        LauncherFactory.create().execute(request().selectors(selectClass(SAMPLES + sampleClass)).build(), outcomes);
        return outcomes;
    }

    private static final class Outcomes implements TestExecutionListener {
        private final Set<String> passedMethods = new TreeSet<>();
        private final Map<String, Throwable> failureByMethod = new TreeMap<>();

        @Override
        public void executionFinished(TestIdentifier descriptor, TestExecutionResult result) {
            if (descriptor.isTest()) {
                String method = ((MethodSource) descriptor.getSource().orElseThrow()).getMethodName();
                result.getThrowable().ifPresentOrElse(
                    failure -> failureByMethod.put(method, failure),
                    () -> passedMethods.add(method)
                );
            }
        }
    }
}

package dev.marzahn.conventions.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder.request;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceConfigurationError;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherFactory;

class SelectedTestsFilterTest {
    private static final String SELECTION_FILE_PROPERTY = "conventions.selectedTests";
    private static final String SAMPLES = "dev.marzahn.conventions.testing.sample.";

    @TempDir
    Path directory;

    @AfterEach
    void clearSelection() {
        System.clearProperty(SELECTION_FILE_PROPERTY);
    }

    @Test
    void aSelectedJupiterClassRunsAllItsTestsAndNoOthers() throws IOException {
        select(SAMPLES + "JupiterCases\n");

        assertEquals(
            List.of("inherited", "inheritedNested", "nested", "parameterized", "parameterized", "plain"),
            testsRun()
        );
    }

    @Test
    void aSelectedVintageClassRunsAllItsTestsAndNoOthers() throws IOException {
        select(SAMPLES + "VintageCases\n");

        assertEquals(List.of("inherited", "nested", "parameterized", "parameterized"), testsRun());
    }

    @Test
    void withoutASelectionFileEveryTestRuns() {
        assertEquals(
            List.of(
                "inherited", "inherited", "inherited", "inherited",
                "inheritedNested", "inheritedNested",
                "neighbour", "neighbour",
                "nested", "nested",
                "parameterized", "parameterized", "parameterized", "parameterized",
                "plain"
            ),
            testsRun()
        );
    }

    @Test
    void anEmptySelectionRunsNoTest() throws IOException {
        select("");

        assertEquals(List.of(), testsRun());
    }

    @Test
    void aMissingSelectionFileFailsTheRun() {
        assertRunFailsWithSelectionAt(directory.resolve("missing.txt"));
    }

    @Test
    void anUnreadableSelectionFileFailsTheRun() {
        assertRunFailsWithSelectionAt(directory);
    }

    private void select(String selection) throws IOException {
        Path file = Files.writeString(directory.resolve("selected-tests.txt"), selection);
        System.setProperty(SELECTION_FILE_PROPERTY, file.toString());
    }

    private static void assertRunFailsWithSelectionAt(Path selectionFile) {
        System.setProperty(SELECTION_FILE_PROPERTY, selectionFile.toString());

        ServiceConfigurationError failure =
            assertThrows(ServiceConfigurationError.class, SelectedTestsFilterTest::testsRun);

        assertTrue(failure.getCause().getMessage().contains(selectionFile.toString()));
    }

    private static List<String> testsRun() {
        PassedTests passed = new PassedTests();
        LauncherFactory.create().execute(
            request().selectors(
                selectClass(SAMPLES + "JupiterCases"),
                selectClass(SAMPLES + "JupiterNeighbour"),
                selectClass(SAMPLES + "VintageCases"),
                selectClass(SAMPLES + "VintageCases$Group"),
                selectClass(SAMPLES + "VintageCases$ParameterizedGroup"),
                selectClass(SAMPLES + "VintageNeighbour")
            ).build(),
            passed
        );
        return passed.methodNames.stream().sorted().toList();
    }

    private static final class PassedTests implements TestExecutionListener {
        private final List<String> methodNames = new ArrayList<>();

        @Override
        public void executionFinished(TestIdentifier test, TestExecutionResult result) {
            if (test.isTest() && result.getStatus() == TestExecutionResult.Status.SUCCESSFUL) {
                methodNames.add(((MethodSource) test.getSource().orElseThrow()).getMethodName());
            }
        }
    }
}

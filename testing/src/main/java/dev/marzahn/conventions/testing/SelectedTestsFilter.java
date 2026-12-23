package dev.marzahn.conventions.testing;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.platform.engine.FilterResult;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.launcher.PostDiscoveryFilter;

public final class SelectedTestsFilter implements PostDiscoveryFilter {
    private static final String SELECTION_FILE_PROPERTY = "conventions.selectedTests";

    private final Predicate<TestDescriptor> selection;

    public SelectedTestsFilter() {
        String selectionFile = System.getProperty(SELECTION_FILE_PROPERTY);
        selection = selectionFile == null ? descriptor -> true : onlyClassesIn(Path.of(selectionFile));
    }

    @Override
    public FilterResult apply(TestDescriptor descriptor) {
        return FilterResult.includedIf(selection.test(descriptor));
    }

    private static Predicate<TestDescriptor> onlyClassesIn(Path selectionFile) {
        Set<String> selectedClasses = readClassNames(selectionFile);
        return descriptor -> testClassOf(descriptor)
            .map(testClass -> selectedClasses.contains(testClass.getName()))
            .orElse(true);
    }

    private static Set<String> readClassNames(Path selectionFile) {
        try {
            return Set.copyOf(Files.readAllLines(selectionFile));
        } catch (IOException e) {
            throw new UncheckedIOException(
                "Cannot read the test selection " + selectionFile.toAbsolutePath()
                    + " named by the system property " + SELECTION_FILE_PROPERTY,
                e
            );
        }
    }

    private static Optional<Class<?>> testClassOf(TestDescriptor descriptor) {
        return descriptor.getParent()
            .flatMap(SelectedTestsFilter::testClassOf)
            .or(() -> descriptor.getSource()
                .filter(ClassSource.class::isInstance)
                .map(ClassSource.class::cast)
                .map(source -> topLevelClassOf(source.getJavaClass())));
    }

    private static Class<?> topLevelClassOf(Class<?> nestedOrTopLevel) {
        Class<?> enclosing = nestedOrTopLevel.getEnclosingClass();
        return enclosing == null ? nestedOrTopLevel : topLevelClassOf(enclosing);
    }
}

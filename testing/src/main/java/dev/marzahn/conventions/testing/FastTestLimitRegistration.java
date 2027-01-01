package dev.marzahn.conventions.testing;

import org.junit.platform.engine.ConfigurationParameters;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestPlan;

public final class FastTestLimitRegistration implements TestExecutionListener {
    private static final String AUTODETECTION_ENABLED = "junit.jupiter.extensions.autodetection.enabled";
    private static final String AUTODETECTION_INCLUDE = "junit.jupiter.extensions.autodetection.include";
    private static final String EVERY_EXTENSION = "*";

    @Override
    public void testPlanExecutionStarted(TestPlan testPlan) {
        if (TestProcess.getCurrent().getFastTestLimit() != null) {
            String include = includeWithLimit(testPlan.getConfigurationParameters());
            System.setProperty(AUTODETECTION_ENABLED, "true");
            System.setProperty(AUTODETECTION_INCLUDE, include);
        }
    }

    private static String includeWithLimit(ConfigurationParameters configured) {
        String limit = FastTestLimit.class.getName();
        boolean appDetectsExtensions = configured.getBoolean(AUTODETECTION_ENABLED).orElse(false);
        return appDetectsExtensions
            ? configured.get(AUTODETECTION_INCLUDE).orElse(EVERY_EXTENSION) + "," + limit
            : limit;
    }
}

package dev.marzahn.conventions.testing

import java.util.concurrent.atomic.AtomicReference
import org.junit.platform.launcher.LauncherSession
import org.junit.platform.launcher.LauncherSessionListener

class TestResultsRegistration : LauncherSessionListener {
    override fun launcherSessionOpened(session: LauncherSession) {
        val startedByATest = !outermostSession.compareAndSet(null, session)
        if (startedByATest) return
        TestProcess.current.recorder?.let { session.launcher.registerTestExecutionListeners(it) }
    }

    override fun launcherSessionClosed(session: LauncherSession) {
        outermostSession.compareAndSet(session, null)
    }

    private companion object {
        val outermostSession = AtomicReference<LauncherSession?>()
    }
}

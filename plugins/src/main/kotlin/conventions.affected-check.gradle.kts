import dev.marzahn.conventions.gradle.registerAffectedCheck
import dev.marzahn.conventions.gradle.registerFailureVerdict

private val changedFiles = registerAffectedCheck()
registerFailureVerdict(changedFiles)

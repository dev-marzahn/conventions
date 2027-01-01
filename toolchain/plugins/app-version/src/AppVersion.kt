package dev.marzahn.conventions.toolchain.version

private const val VERSION_VARIABLE = "CONVENTIONS_VERSION"
private const val VERSION_WITHOUT_VARIABLE = "0.0.0"

private const val ANDROID_VERSION_CODE_LIMIT = 2_100_000_000
private const val CODE_OF_0_0_0 = 10_000
private const val CODES_PER_PATCH = 100
private const val CODES_PER_MINOR = 100 * CODES_PER_PATCH
private const val CODES_PER_MAJOR = 100 * CODES_PER_MINOR
private const val MAX_MINOR_AND_PATCH = 99
private const val MAX_MAJOR = (ANDROID_VERSION_CODE_LIMIT - CODE_OF_0_0_0) / CODES_PER_MAJOR - 1

private val VERSION = Regex("""v?((\d+)\.(\d+)\.(\d+)(?:\+\d+\.[0-9a-f]{7,40})?)""")

internal data class AppVersion(val name: String, val code: Int) {
    companion object {
        fun ofBuild(): AppVersion = parse(System.getenv(VERSION_VARIABLE) ?: VERSION_WITHOUT_VARIABLE)

        fun parse(text: String): AppVersion {
            val match = requireNotNull(VERSION.matchEntire(text)) {
                "$VERSION_VARIABLE is '$text', but must be X.Y.Z or X.Y.Z+N.<sha>."
            }
            val (name, major, minor, patch) = match.destructured

            fun part(label: String, digits: String, max: Int): Int =
                requireNotNull(digits.toIntOrNull()?.takeIf { it <= max }) {
                    "$VERSION_VARIABLE is '$text', but its $label number can be at most $max in X.Y.Z or " +
                        "X.Y.Z+N.<sha>, to fit Android's versionCode limit of $ANDROID_VERSION_CODE_LIMIT."
                }

            return AppVersion(
                name = name,
                code = CODE_OF_0_0_0 +
                    part("first", major, MAX_MAJOR) * CODES_PER_MAJOR +
                    part("second", minor, MAX_MINOR_AND_PATCH) * CODES_PER_MINOR +
                    part("third", patch, MAX_MINOR_AND_PATCH) * CODES_PER_PATCH,
            )
        }
    }
}

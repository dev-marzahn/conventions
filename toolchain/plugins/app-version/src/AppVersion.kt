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
private const val LOWEST_MAJOR_OF_A_DMG = 1

private val VERSION = Regex("""v?((\d+)\.(\d+)\.(\d+)(?:\+\d+\.[0-9a-f]{7,40})?)""")

internal data class AppVersion(val name: String, val code: Int, val desktop: String?) {
    companion object {
        fun ofBuild(): AppVersion = parse(System.getenv(VERSION_VARIABLE) ?: VERSION_WITHOUT_VARIABLE)

        fun parse(text: String): AppVersion {
            val match = requireNotNull(VERSION.matchEntire(text)) {
                "$VERSION_VARIABLE is '$text', but must be X.Y.Z or X.Y.Z+N.<sha>."
            }
            val (name, majorDigits, minorDigits, patchDigits) = match.destructured

            fun part(label: String, digits: String, max: Int): Int =
                requireNotNull(digits.toIntOrNull()?.takeIf { it <= max }) {
                    "$VERSION_VARIABLE is '$text', but its $label number can be at most $max in X.Y.Z or " +
                        "X.Y.Z+N.<sha>, to fit Android's versionCode limit of $ANDROID_VERSION_CODE_LIMIT."
                }

            val major = part("first", majorDigits, MAX_MAJOR)
            val minor = part("second", minorDigits, MAX_MINOR_AND_PATCH)
            val patch = part("third", patchDigits, MAX_MINOR_AND_PATCH)

            return AppVersion(
                name = name,
                code = CODE_OF_0_0_0 + major * CODES_PER_MAJOR + minor * CODES_PER_MINOR + patch * CODES_PER_PATCH,
                desktop = "$major.$minor.$patch".takeIf { major >= LOWEST_MAJOR_OF_A_DMG },
            )
        }
    }
}

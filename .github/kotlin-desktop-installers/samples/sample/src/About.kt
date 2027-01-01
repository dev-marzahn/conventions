import dev.marzahn.conventions.features.Features
import dev.marzahn.conventions.version.AppVersion

const val ABOUT = "version ${AppVersion.NAME}, preview ${Features.PREVIEW}"

object About {
    @JvmStatic
    fun main(arguments: Array<String>) = println(ABOUT)
}

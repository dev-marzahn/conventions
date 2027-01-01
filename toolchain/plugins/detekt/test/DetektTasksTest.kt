package dev.marzahn.conventions.toolchain.detekt

import dev.marzahn.conventions.testing.TimeLimit
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.io.path.createTempDirectory
import kotlin.io.path.div
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import org.jetbrains.amper.plugins.CompilationType.Main
import org.jetbrains.amper.plugins.Platform.Android

@TimeLimit(seconds = 40)
class DetektTasksTest {
    private val project = createTempDirectory().toRealPath()

    @AfterTest
    fun deleteProject() {
        project.toFile().deleteRecursively()
    }

    private fun module(sourceSets: List<SourceSet>, compiler: CompilerSettings = CompilerFixture()) =
        ModuleFixture(project, sourceSets, compiler)

    private fun droppedCause(name: String) =
        "package app\n\nfun $name(text: String): Int? = runCatching { text.toInt() }.getOrNull()\n"

    private fun calls(name: String, guard: String = "") =
        "package app\n\nfun $name(device: android.os.Device) {\n    ${guard}device.start()\n}\n"

    @Test
    fun `a problem that needs types is found in the code of every platform and its tests`() {
        val library = module(jvmAndAndroidLibrary)
        library.write("src/app/Shared.kt", droppedCause("shared"))
        library.write("src@android/app/OnAndroid.kt", droppedCause("onAndroid"))
        library.write("test/app/Tested.kt", droppedCause("tested"))
        library.write("test@jvm/app/TestedOnJvm.kt", droppedCause("testedOnJvm"))

        assertEquals(
            listOf(
                "hostTestAndroid: test/app/Tested.kt FallbackWithoutCause",
                "mainAndroid: src/app/Shared.kt FallbackWithoutCause",
                "mainAndroid: src@android/app/OnAndroid.kt FallbackWithoutCause",
                "mainJvm: src/app/Shared.kt FallbackWithoutCause",
                "testJvm: test/app/Tested.kt FallbackWithoutCause",
                "testJvm: test@jvm/app/TestedOnJvm.kt FallbackWithoutCause",
            ),
            library.findings(),
        )
    }

    @Test
    fun `each variant of an Android app is analysed with the shared code and without the other variants`() {
        val app = module(androidApp)
        app.write("src/app/Title.kt", "package app\n\nfun title(): String = label()\n")
        app.write("src@debug/app/Label.kt", "package app\n\nfun label(): String = \"debug\".uppercase()\n")
        app.write("src@release/app/Label.kt", droppedCause("size") + "\nfun label(): String = \"release\".uppercase()\n")
        app.write("test/app/TitleCheck.kt", droppedCause("tested"))

        assertEquals(
            listOf(
                "debugUnitTest: test/app/TitleCheck.kt FallbackWithoutCause",
                "release: src@release/app/Label.kt FallbackWithoutCause",
            ),
            app.findings(),
        )
    }

    @Test
    fun `release code can't use a class that only the debug variant has`() {
        val app = module(androidApp)
        app.addCompiledForAndroid(DeviceSupport::class.java)
        val support = DeviceSupport::class.java
        val folder = support.packageName.replace('.', '/')
        app.write("src@debug/$folder/DeviceSupport.kt", "package ${support.packageName}\n\nobject DeviceSupport\n")
        app.write("src@release/app/Start.kt", "package app\n\nval starts: Boolean = ${support.name}.startsDevices\n")

        assertEquals(listOf("release: src@release/app/Start.kt UnresolvedCode"), app.findings().distinct())
    }

    @Test
    fun `release code can use a compiled class that no variant's folder declares`() {
        val app = module(androidApp)
        app.addCompiledForAndroid(DeviceSupport::class.java)
        app.write("src@debug/app/Label.kt", "package app\n\nconst val LABEL: String = \"debug\"\n")
        app.write("src@release/app/Start.kt", "package app\n\nval starts: Boolean = ${DeviceSupport::class.java.name}.startsDevices\n")

        assertEquals(emptyList(), app.findings())
    }

    @Test
    fun `release code can use the Java code in its own folder`() {
        val app = module(androidApp)
        app.write(
            "src@release/app/Channel.java",
            "package app;\n\npublic class Channel {\n    public static int nameLength(android.os.Device device) { return 7; }\n}\n",
        )
        app.write("src@release/app/Start.kt", "package app\n\nval length: Int = Channel.nameLength(android.os.Device())\n")

        assertEquals(emptyList(), app.findings())
    }

    @Test
    fun `Java code of a variant that needs its Kotlin code is named as unusable`() {
        val app = module(androidApp)
        app.write("src@release/app/Channel.java", "package app;\n\npublic class Channel extends Base {\n}\n")
        app.write("src@release/app/Base.kt", "package app\n\nopen class Base\n\nval channel: Base = Channel()\n")

        val output = outputOf { app.findings() }

        assertContains(output, "library: detekt can't use the Java code in src@release")
    }

    @Test
    fun `tests need no visibility modifiers in explicit API mode`() {
        val library = module(jvmLibrary, CompilerFixture(explicitApi = "strict"))
        library.write("src/app/Size.kt", "package app\n\nfun size(): Int = \"app\".length\n")
        library.write("test/app/SizeTest.kt", "package app\n\nclass SizeTest {\n    fun size(): Int = \"app\".length\n}\n")

        assertEquals(listOf("main: src/app/Size.kt UnresolvedCode"), library.findings())
    }

    @Test
    fun `code for Java 8 is analysed`() {
        val library = module(jvmLibrary, CompilerFixture(jvmRelease = "8"))
        library.write("src/app/Size.kt", droppedCause("size"))

        assertEquals(listOf("main: src/app/Size.kt FallbackWithoutCause"), library.findings())
    }

    @Test
    fun `an API above minSdk is reported in Android main code only, unless a guard covers it`() {
        val library = module(jvmAndAndroidLibrary)
        library.write("src@android/app/Calls.kt", calls("unguarded"))
        library.write("src@android/app/Guarded.kt", calls("guarded", "if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) "))
        library.write("test@android/app/Tested.kt", calls("tested"))

        assertEquals(listOf("mainAndroid: src@android/app/Calls.kt NewApi"), library.findings())
    }

    @Test
    fun `the module's config wins over the project's, and the project's over the shared one`() {
        val library = module(jvmLibrary)
        library.write("src/app/Size.kt", droppedCause("size"))

        library.writeForProject("config/detekt/detekt.yml", "conventions:\n  FallbackWithoutCause:\n    active: false\n")
        assertEquals(emptyList(), library.findings())

        library.write("detekt.yml", "conventions:\n  FallbackWithoutCause:\n    active: true\n")
        assertEquals(listOf("main: src/app/Size.kt FallbackWithoutCause"), library.findings())
    }

    @Test
    fun `a file directly in a source folder may name a package, unless the project or the module forbids it`() {
        val library = module(jvmLibrary)
        library.write("src/Size.kt", "package app\n\nfun size(text: String): Int = text.length\n")
        library.write("test/SizeTest.kt", "package app\n\nfun tested(text: String): Int = text.length\n")
        fun ruleSetTo(active: Boolean) = "naming:\n  InvalidPackageDeclaration:\n    active: $active\n"
        val reported = listOf(
            "main: src/Size.kt InvalidPackageDeclaration",
            "test: test/SizeTest.kt InvalidPackageDeclaration",
        )
        assertEquals(emptyList(), library.findings())

        library.writeForProject("config/detekt/detekt.yml", ruleSetTo(active = true))
        assertEquals(reported, library.findings())

        library.writeForProject("config/detekt/detekt.yml", ruleSetTo(active = false))
        library.write("detekt.yml", ruleSetTo(active = true))
        assertEquals(reported, library.findings())
    }

    @Test
    fun `a rule that leaves tests out does so in every test folder, and the project can turn it back on`() {
        val library = module(jvmAndAndroidLibrary)
        library.write("src@jvm/app/First.kt", "package app\n\nfun first(text: String?): Char = text!![0]\n")
        library.write("test@jvm/app/FirstTest.kt", "package app\n\nfun last(text: String?): Char = text!![0]\n")
        assertEquals(listOf("mainJvm: src@jvm/app/First.kt UnsafeCallOnNullableType"), library.findings())

        library.writeForProject(
            "config/detekt/detekt.yml",
            "potential-bugs:\n  UnsafeCallOnNullableType:\n    excludes: []\n",
        )
        assertContains(library.findings(), "testJvm: test@jvm/app/FirstTest.kt UnsafeCallOnNullableType")
    }

    @Test
    fun `tests that drive an app may force a value, also if the project excludes only its test folders`() {
        val walk = module(listOf(SourceSet(Android, Main, "src")))
        walk.writeForProject(
            "config/detekt/detekt.yml",
            "potential-bugs:\n  UnsafeCallOnNullableType:\n    excludes: ['**/test/**']\n",
        )
        walk.write("src/app/Walk.kt", "package app\n\nfun first(text: String?): Char = text!![0]\n")

        walk.write("module.yaml", "product: android/test\n")
        assertEquals(listOf("main: src/app/Walk.kt UnsafeCallOnNullableType"), walk.findings())

        walk.write("module.yaml", "product: android/test\ntestedApp: ../app\n")
        assertEquals(emptyList(), walk.findings())
    }

    @Test
    fun `rules for tests and rules for app code each keep to their folders`() {
        val library = module(jvmAndAndroidLibrary)
        library.writeForProject(
            "config/detekt/detekt.yml",
            "style:\n  ForbiddenMethodCall:\n    methods: ['kotlin.io.println']\n",
        )
        fun waits(name: String, inPackage: String = "app") =
            "package $inPackage\n\nimport kotlinx.coroutines.runBlocking\n\n" +
                "fun $name() {\n    Thread.sleep(1L)\n    runBlocking { println() }\n}\n"
        library.write("src/test/Waits.kt", waits("inPackageNamedTest", inPackage = "test"))
        library.write("src@jvm/app/Waits.kt", waits("onJvm"))
        library.write("src@android/app/Waits.kt", waits("onAndroid"))
        library.write("test/app/WaitsTest.kt", waits("tested"))
        library.write("test@jvm/app/WaitsTest.kt", waits("testedOnJvm"))
        library.write("test@android/app/WaitsTest.kt", waits("testedOnAndroid"))

        val inAppCode = setOf("ForbiddenMethodCall", "RunBlockingOutsideMain")
        val inTests = setOf("RealTimeWait")
        assertEquals(
            mapOf(
                "hostTestAndroid: test/app/WaitsTest.kt" to inTests,
                "hostTestAndroid: test@android/app/WaitsTest.kt" to inTests,
                "mainAndroid: src/test/Waits.kt" to inAppCode,
                "mainAndroid: src@android/app/Waits.kt" to inAppCode,
                "mainJvm: src/test/Waits.kt" to inAppCode,
                "mainJvm: src@jvm/app/Waits.kt" to inAppCode,
                "testJvm: test/app/WaitsTest.kt" to inTests,
                "testJvm: test@jvm/app/WaitsTest.kt" to inTests,
            ),
            library.findings().groupBy({ it.substringBeforeLast(' ') }, { it.substringAfterLast(' ') })
                .mapValues { (_, rules) -> rules.toSet() },
        )
    }

    @Test
    fun `the project can move a folder from tests to app code`() {
        val library = module(jvmAndAndroidLibrary)
        library.write("test@jvm/app/Waits.kt", "package app\n\nfun waits() {\n    Thread.sleep(1L)\n}\n")
        assertEquals(listOf("testJvm: test@jvm/app/Waits.kt RealTimeWait"), library.findings())

        library.writeForProject(
            "config/detekt/detekt.yml",
            "conventions:\n  mainSourceRoots: ['library/test@jvm']\n  testSourceRoots: ['library/test']\n",
        )
        assertEquals(emptyList(), library.findings())
    }

    @Test
    fun `written baselines are named after the analysis and accept what is there`() {
        val library = module(jvmAndAndroidLibrary)
        library.write("src/app/Shared.kt", droppedCause("shared"))
        library.write("test/app/Tested.kt", droppedCause("tested"))

        library.writeBaselines()

        listOf("mainJvm", "mainAndroid", "testJvm", "hostTestAndroid").forEach {
            assertContains(library.read("detekt-baseline-$it.xml"), "FallbackWithoutCause:")
        }
        assertEquals(emptyList(), library.findings())
        library.write("src@jvm/app/Added.kt", droppedCause("added"))
        assertEquals(listOf("mainJvm: src@jvm/app/Added.kt FallbackWithoutCause"), library.findings())
    }

    @Test
    fun `a baseline per target is read before the one of both targets, and that one before the module's`() {
        val library = module(jvmAndAndroidLibrary)
        library.write("src/app/Shared.kt", droppedCause("shared"))
        library.writeBaselines()
        val accepting = library.read("detekt-baseline-mainJvm.xml")
        val empty = accepting.lines().filterNot { "<ID>" in it }.joinToString("\n")
        fun findingsWith(vararg baselines: Pair<String, String>): List<String> {
            project.resolve("library").toFile().listFiles { file -> "baseline" in file.name }?.forEach { it.delete() }
            baselines.forEach { (name, text) -> library.write(name, text) }
            return library.findings().map { it.substringBefore(':') }
        }

        assertEquals(emptyList(), findingsWith("detekt-baseline.xml" to accepting))
        assertEquals(emptyList(), findingsWith("detekt-baseline.xml" to empty, "detekt-baseline-main.xml" to accepting))
        assertEquals(
            listOf("mainJvm"),
            findingsWith("detekt-baseline-main.xml" to accepting, "detekt-baseline-mainJvm.xml" to empty),
        )
    }

    @Test
    fun `a module with one target and an Android app keep the baseline names they have with Gradle`() {
        val library = module(jvmLibrary)
        library.write("src/app/Size.kt", droppedCause("size"))
        library.write("test/app/Tested.kt", droppedCause("tested"))
        library.writeBaselines()
        assertEquals(listOf(true, true), listOf("main", "test").map { library.has("detekt-baseline-$it.xml") })

        val app = module(androidApp)
        app.write("src@smoke/app/Smoke.kt", droppedCause("smoke"))
        app.writeBaselines()
        assertEquals(
            listOf(true, true, true, false),
            listOf("debug", "smoke", "debugUnitTest", "release").map { app.has("detekt-baseline-$it.xml") },
        )
    }

    @Test
    fun `a further rule set checks only the modules that name it`() {
        val furtherRules = listOf(writeJarOfFurtherRuleSet(project / "further-rules.jar"))
        fun findingsWith(ruleSetJars: List<Path>): List<String> =
            ModuleFixture(project, jvmLibrary, ruleSetJars = ruleSetJars)
                .apply { write("src/app/Size.kt", droppedCause("size")) }
                .findings()

        val ofEveryModule = listOf("main: src/app/Size.kt FallbackWithoutCause")
        assertEquals(ofEveryModule, findingsWith(emptyList()))
        assertEquals(ofEveryModule + "main: src/app/Size.kt NoFunctions", findingsWith(furtherRules).sorted())
        assertEquals(ofEveryModule, findingsWith(emptyList()))
    }

    @Test
    fun `code that detekt can't resolve fails the check, but not on listed files`() {
        val library = module(jvmLibrary)
        library.write("detekt.yml", "conventions:\n  UnresolvedCode:\n    active: true\n")
        library.write("src/app/Size.kt", "package app\n\nval size: Int = missing()\n")

        assertEquals(listOf("main: src/app/Size.kt UnresolvedCode"), library.findings())
        assertEquals(emptyList(), library.findings(listOfFiles("library/src/app/Size.kt")))
    }

    @Test
    fun `a module without code for detekt says so`() {
        val library = module(iosLibrary)
        library.write("src/app/Size.kt", droppedCause("size"))

        assertContains(outputOf { library.check() }, "library: detekt found no Kotlin code")
    }

    @Test
    fun `a minSdk that only some platforms have is named`() {
        val library = module(jvmAndAndroidLibrary)
        library.write("module.yaml", "product: kmp/lib\nsettings@android:\n  android:\n    minSdk: 33\n")
        library.write("src@android/app/Plain.kt", "package app\n\nfun length(text: String): Int = text.length\n")

        assertContains(outputOf { library.check() }, "detekt doesn't see the minSdk in settings@android of library/module.yaml")
    }

    @Test
    fun `a minSdk that only some platforms have is named in a template of a template`() {
        val library = module(jvmAndAndroidLibrary)
        library.write("module.yaml", "product: kmp/lib\napply: ['//templates/app.module-template.yaml']\n")
        library.writeForProject("templates/app.module-template.yaml", "apply:\n  - ./android.module-template.yaml\n")
        library.writeForProject(
            "templates/android.module-template.yaml",
            "apply:\n  - ./app.module-template.yaml\nsettings@android:\n  android:\n    minSdk: 33\n",
        )

        assertContains(
            outputOf { library.check() },
            "detekt doesn't see the minSdk in settings@android of templates/android.module-template.yaml",
        )
    }

    @Test
    fun `given a list of files, only those are analysed, and what they use of the others may be unresolved`() {
        val library = module(jvmLibrary)
        library.write("src/app/Changed.kt", droppedCause("changed") + "\nval size: Int? = unchanged(\"1\")\n")
        library.write("src/app/Unchanged.kt", droppedCause("unchanged"))

        assertEquals(
            listOf("main: src/app/Changed.kt FallbackWithoutCause"),
            library.findings(listOfFiles("library/src/app/Changed.kt")),
        )
    }

    @Test
    fun `a guard from a compiled file that isn't listed covers an API above minSdk`() {
        val library = module(jvmAndAndroidLibrary)
        library.addCompiledForAndroid(DeviceSupport::class.java)
        val guard = "if (${DeviceSupport::class.qualifiedName}.startsDevices) "
        library.write("src@android/app/Calls.kt", calls("unguarded"))
        library.write("src@android/app/Guarded.kt", calls("guarded", guard))

        assertEquals(
            listOf("mainAndroid: src@android/app/Calls.kt NewApi"),
            library.findings(listOfFiles("library/src@android/app/Calls.kt", "library/src@android/app/Guarded.kt")),
        )
    }

    @Test
    fun `release code can use a compiled class from a shared file named like one of the debug variant`() {
        val app = module(androidApp)
        app.addCompiledForAndroid(DeviceSupport::class.java)
        val support = DeviceSupport::class.java
        val folder = support.packageName.replace('.', '/')
        app.write("src/$folder/DeviceSupport.kt", "package ${support.packageName}\n\nobject DeviceSupport\n")
        app.write("src@debug/$folder/DeviceSupport.kt", "package ${support.packageName}\n\nobject DebugSupport\n")
        app.write("src@release/app/Guarded.kt", calls("guarded", "if (${support.name}.startsDevices) "))

        assertEquals(emptyList(), app.findings(listOfFiles("library/src@release/app/Guarded.kt")))
    }

    @Test
    fun `a listed test knows whether a design value it uses comes from unlisted app code or an unlisted test`() {
        val support = DeviceSupport::class.qualifiedName
        fun findingsIn(folder: String, addCompiled: ModuleFixture.() -> Unit): List<String> {
            val library = ModuleFixture(project / folder, jvmAndAndroidLibrary)
            library.addCompiled()
            library.write(
                "test@android/app/WidthTest.kt",
                "package app\n\nimport $support\nimport kotlin.test.assertEquals\n\n" +
                    "fun test(width: Int) = assertEquals(DeviceSupport.screenWidthPx, width)\n",
            )
            return library.findings(listOfFiles("library/test@android/app/WidthTest.kt"))
        }

        val supportClass = DeviceSupport::class.java
        assertEquals(emptyList(), findingsIn("fromTest") { addCompiledTests("libraryandroidTestdebug", supportClass) })
        assertEquals(
            listOf("hostTestAndroid: test@android/app/WidthTest.kt RestatedDesignValue"),
            findingsIn("fromAppCode") {
                addCompiledForAndroid(supportClass)
                addCompiledTests("libraryandroidTestdebug")
            },
        )
    }

    private val startTest = "package app\n\nfun starts(): Boolean? =\n" +
        "    runCatching { ${DeviceSupport::class.qualifiedName}.startsDevices }.getOrNull()\n"

    @Test
    fun `a listed test is checked with the types of an unlisted test`() {
        val library = module(jvmAndAndroidLibrary)
        library.addCompiledTests("libraryandroidTestdebug", DeviceSupport::class.java)
        library.write("test@android/app/StartTest.kt", startTest)

        assertEquals(
            listOf("hostTestAndroid: test@android/app/StartTest.kt FallbackWithoutCause"),
            library.findings(listOfFiles("library/test@android/app/StartTest.kt")),
        )
    }

    @Test
    fun `a listed test is checked with the types of an unlisted test in a module that has only tests`() {
        val library = module(jvmLibrary)
        library.addCompiledTests("libraryjvmTest", DeviceSupport::class.java)
        library.write("test/app/StartTest.kt", startTest)

        assertEquals(
            listOf("test: test/app/StartTest.kt FallbackWithoutCause"),
            library.findings(listOfFiles("library/test/app/StartTest.kt")),
        )
    }

    @Test
    fun `a listed test fails the run if its module's tests aren't compiled`() {
        val library = module(jvmLibrary)
        library.write("test/app/StartTest.kt", startTest)

        val failure = assertFailsWith<IllegalStateException> {
            library.check(listOfFiles("library/test/app/StartTest.kt"))
        }

        assertContains(failure.message.orEmpty(), "library: the tests are not compiled")
    }

    private fun listOfFiles(vararg files: String) =
        (project / "changed.txt").apply { writeText(files.joinToString("\n")) }

    @Test
    fun `analyses that run at the same time find what they find one after the other`() {
        val modules = List(6) { number ->
            ModuleFixture((project / "$number").toFile().apply { mkdirs() }.toPath(), jvmAndAndroidLibrary).apply {
                write("src/app/Shared$number.kt", droppedCause("shared$number"))
                write("src@android/app/Calls$number.kt", calls("calls$number"))
                write("test/app/Tested$number.kt", droppedCause("tested$number"))
            }
        }
        val oneAfterTheOther = modules.map { it.findings() }

        val atTheSameTime = Executors.newFixedThreadPool(modules.size).use { threads ->
            threads.invokeAll(modules.map { Callable { it.findings() } }).map { it.get() }
        }

        assertFalse(oneAfterTheOther.any { it.isEmpty() })
        assertEquals(oneAfterTheOther, atTheSameTime)
    }

    private fun outputOf(action: () -> Unit): String {
        val original = System.out
        val captured = ByteArrayOutputStream()
        System.setOut(PrintStream(captured))
        try {
            action()
        } finally {
            System.setOut(original)
        }
        return captured.toString()
    }
}

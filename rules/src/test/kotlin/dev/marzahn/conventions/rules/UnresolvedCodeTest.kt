package dev.marzahn.conventions.rules

import java.io.File
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class UnresolvedCodeTest {
    @get:Rule val project = TemporaryFolder()
    @get:Rule val preReleaseLibrary = TemporaryFolder()

    @Test
    fun `each compiler error is reported at its line with its name and message`() {
        project.source("main", "Shapes", """
            package app

            val corners = cornersOf("circle")
            val sides: Int = "none"; val edges = edgesOf("circle")
        """)

        assertEquals(
            listOf(
                "Shapes.kt:3: detekt can't resolve this code: UNRESOLVED_REFERENCE: Unresolved reference 'cornersOf'.",
                "Shapes.kt:4: detekt can't resolve this code: INITIALIZER_TYPE_MISMATCH: " +
                    "Initializer type mismatch: expected 'Int', actual 'String'.",
                "Shapes.kt:4: detekt can't resolve this code: UNRESOLVED_REFERENCE: Unresolved reference 'edgesOf'.",
            ),
            project.unresolvedCode(),
        )
    }

    @Test
    fun `an error in a declaration is reported at its name, not at its annotations`() {
        project.source("main", "Circle", """
            package app

            interface Shape { fun area(): Int }

            @Suppress("unused")
            class Circle : Shape
        """)

        assertEquals(listOf("Circle.kt:6"), project.unresolvedCode().map { it.substringBefore(": ") })
    }

    @Test
    fun `a compiler warning is not reported`() {
        project.source("main", "Warnings", """
            package app

            @Deprecated("Use area.")
            fun size(): Int = 1

            val deprecated = size()
            val unnecessary = "text"!!
        """)

        assertEquals(emptyList(), project.unresolvedCode())
    }

    @Test
    fun `a class from a pre-release compiler passes, and its use is still checked`() {
        project.source("main", "Radius", """
            package app

            import dev.marzahn.conventions.rules.Shape

            val radius: Int = Shape().radius
            val width = Shape().width
        """)

        assertEquals(
            listOf(
                "Radius.kt:6: detekt can't resolve this code: UNRESOLVED_REFERENCE: " +
                    "Unresolved reference 'width' on receiver of type 'Shape'.",
            ),
            project.unresolvedCode(compiledByPreRelease(Shape::class.java)),
        )
    }

    private fun compiledByPreRelease(type: Class<*>): File {
        val path = "${type.name.replace('.', '/')}.class"
        val compiled = type.classLoader.getResourceAsStream(path)!!.use { it.readBytes() }
        val libraries = preReleaseLibrary.newFolder()
        libraries.resolve(path).apply { parentFile.mkdirs() }.writeBytes(compiled.withPreReleaseFlag())
        return libraries
    }

    private fun ByteArray.withPreReleaseFlag(): ByteArray {
        val flags = Shape::class.java.getAnnotation(Metadata::class.java).extraInt
        val constant = integerConstant(flags)
        val position = (0..size - constant.size).single { start ->
            constant.indices.all { this[start + it] == constant[it] }
        }
        return copyOf().also { integerConstant(flags or PRE_RELEASE_FLAG).copyInto(it, position) }
    }

    private fun integerConstant(value: Int): ByteArray =
        ByteBuffer.allocate(1 + Int.SIZE_BYTES).put(INTEGER_CONSTANT_TAG).putInt(value).array()
}

class Shape {
    val radius = 1
}

private const val PRE_RELEASE_FLAG = 1 shl 1
private const val INTEGER_CONSTANT_TAG: Byte = 3

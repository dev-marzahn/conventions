package dev.marzahn.conventions.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class UnresolvedCodeTest {
    @get:Rule val project = TemporaryFolder()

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
}

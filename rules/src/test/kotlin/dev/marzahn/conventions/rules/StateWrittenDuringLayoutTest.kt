package dev.marzahn.conventions.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class StateWrittenDuringLayoutTest {
    @get:Rule val project = TemporaryFolder()

    @Test
    fun `state writes during layout are reported while effects and handlers stay silent`() {
        runtimeStubs()
        layoutStubs()
        layoutModifierAndBlockSource()
        subcomposeAndPolicySource()
        flowStateWritesSource()

        assertEquals(
            listOf(
                "stateFlow.value = constraints.maxWidth",
                "stateFlow.update { constraints.maxWidth }",
                "stateFlow.tryEmit(constraints.maxWidth)",
                "sharedFlow.tryEmit(constraints.maxWidth)",
                "sharedFlow.emit(constraints.maxWidth)",
                "widthState.value = constraints.maxWidth",
                "intState.intValue = constraints.maxWidth",
                "delegated = constraints.maxWidth",
                "delegated++",
                "items.add(placeable.width)",
                "items[0] = placeable.width",
                "items += placeable.width",
                "widths.put(\"w\", placeable.width)",
                "widths[\"w\"] = placeable.width",
                "listOf(placeable).forEach { p -> delegated = p.width }",
                "widthState.value = measurables.size",
                "items.clear()",
                "widthState.value = constraints.maxWidth",
                "state.value = 42",
            ),
            project.findings("StateWrittenDuringLayout", MutableStateFlow::class.java),
        )
    }

    private fun layoutModifierAndBlockSource() {
        project.source("main", "LayoutStateWrites", """
            package app

            import androidx.compose.runtime.*
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.layout.*

            @Composable
            fun BadLayouts(onClick: () -> Unit) {
                val widthState = remember { mutableStateOf(0) }
                val intState = remember { mutableIntStateOf(0) }
                var delegated by remember { mutableStateOf(0) }
                val items = remember { mutableStateListOf<Int>() }
                val widths = remember { mutableStateMapOf<String, Int>() }
                var plainLocal = 0

                Layout(
                    content = {
                        LaunchedEffect(Unit) { widthState.value = 1; delegated = 1; items.add(1) }
                        Clickable(onClick = { widthState.value = 2; delegated = 2; widths["a"] = 2 })
                    },
                    modifier = Modifier
                        .onPlaced { widthState.value = it }
                        .onSizeChanged { delegated = it }
                        .layout { measurable, constraints ->
                            widthState.value = constraints.maxWidth
                            intState.intValue = constraints.maxWidth
                            delegated = constraints.maxWidth
                            delegated++
                            plainLocal = constraints.maxWidth
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) {
                                items.add(placeable.width)
                                items[0] = placeable.width
                                items += placeable.width
                                widths.put("w", placeable.width)
                                widths["w"] = placeable.width
                                listOf(placeable).forEach { p -> delegated = p.width }
                                val readSize = items.size + (widths["w"] ?: 0)
                                placeable.place(readSize, 0)
                            }
                        },
                ) { measurables, constraints ->
                    widthState.value = measurables.size
                    val placeables = measurables.map { it.measure(constraints) }
                    layout(constraints.maxWidth, 0) { placeables.forEach { it.place(0, 0) } }
                }
            }

            @Composable
            fun Clickable(onClick: () -> Unit) = onClick()
        """)
    }

    private fun subcomposeAndPolicySource() {
        project.source("main", "SubcomposeStateWrites", """
            package app

            import androidx.compose.runtime.Composable
            import androidx.compose.runtime.LaunchedEffect
            import androidx.compose.runtime.MutableState
            import androidx.compose.runtime.getValue
            import androidx.compose.runtime.mutableStateListOf
            import androidx.compose.runtime.mutableStateOf
            import androidx.compose.runtime.remember
            import androidx.compose.runtime.setValue
            import androidx.compose.ui.layout.Layout
            import androidx.compose.ui.layout.MeasurePolicy
            import androidx.compose.ui.layout.MeasureScope
            import androidx.compose.ui.layout.SubcomposeLayout

            @Composable
            fun BadSubcompose() {
                val widthState = remember { mutableStateOf(0) }
                var delegated by remember { mutableStateOf(0) }
                val items = remember { mutableStateListOf<Int>() }

                SubcomposeLayout { constraints ->
                    val slots = subcompose("slot") {
                        LaunchedEffect(Unit) { widthState.value = 3 }
                        Clickable(onClick = { delegated = 3 })
                    }
                    items.clear()
                    val placeables = slots.map { it.measure(constraints) }
                    layout(constraints.maxWidth, 0) { placeables.forEach { it.place(0, 0) } }
                }

                val policy = MeasurePolicy { _, constraints ->
                    widthState.value = constraints.maxWidth
                    layout(0, 0) {}
                }
                Layout(content = {}, measurePolicy = policy)
            }

            private fun MeasureScope.measureHelper(state: MutableState<Int>) {
                state.value = 42
            }
        """)
    }

    private fun flowStateWritesSource() {
        project.source("main", "FlowStateWrites", """
            package app

            import androidx.compose.runtime.Composable
            import androidx.compose.runtime.LaunchedEffect
            import androidx.compose.ui.Modifier
            import androidx.compose.ui.layout.MeasureScope
            import androidx.compose.ui.layout.layout
            import kotlinx.coroutines.flow.MutableSharedFlow
            import kotlinx.coroutines.flow.MutableStateFlow
            import kotlinx.coroutines.flow.update

            @Composable
            fun FlowLayouts(stateFlow: MutableStateFlow<Int>, sharedFlow: MutableSharedFlow<Int>) {
                LaunchedEffect(Unit) {
                    stateFlow.value = 1
                    stateFlow.update { 1 }
                    stateFlow.tryEmit(1)
                    sharedFlow.tryEmit(1)
                    sharedFlow.emit(1)
                }
                Clickable(onClick = {
                    stateFlow.value = 2
                    stateFlow.update { 2 }
                    stateFlow.tryEmit(2)
                    sharedFlow.tryEmit(2)
                })
                Modifier.layout { measurable, constraints ->
                    stateFlow.value = constraints.maxWidth
                    stateFlow.update { constraints.maxWidth }
                    stateFlow.tryEmit(constraints.maxWidth)
                    sharedFlow.tryEmit(constraints.maxWidth)
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }
            }

            private suspend fun MeasureScope.emitInMeasure(sharedFlow: MutableSharedFlow<Int>, constraints: androidx.compose.ui.layout.Constraints) {
                sharedFlow.emit(constraints.maxWidth)
            }
        """)
    }

    private fun runtimeStubs() {
        project.source("main", "ComposeStubs", """
            package androidx.compose.runtime

            import kotlin.reflect.KProperty

            @Target(AnnotationTarget.FUNCTION, AnnotationTarget.TYPE)
            annotation class Composable

            interface State<out T> { val value: T }
            interface MutableState<T> : State<T> { override var value: T }
            interface MutableIntState : MutableState<Int> { var intValue: Int }

            operator fun <T> State<T>.getValue(thisObj: Any?, property: KProperty<*>): T = value
            operator fun <T> MutableState<T>.setValue(thisObj: Any?, property: KProperty<*>, value: T) {
                this.value = value
            }

            fun <T> mutableStateOf(value: T): MutableState<T> = object : MutableState<T> {
                override var value: T = value
            }
            fun mutableIntStateOf(value: Int): MutableIntState = object : MutableIntState {
                override var intValue: Int = value
                override var value: Int
                    get() = intValue
                    set(v) { intValue = v }
            }

            @Composable fun <T> remember(calculation: () -> T): T = calculation()
            @Composable fun LaunchedEffect(key1: Any?, block: suspend () -> Unit) {}

            fun <T> mutableStateListOf(): androidx.compose.runtime.snapshots.SnapshotStateList<T> =
                androidx.compose.runtime.snapshots.SnapshotStateList()
            fun <K, V> mutableStateMapOf(): androidx.compose.runtime.snapshots.SnapshotStateMap<K, V> =
                androidx.compose.runtime.snapshots.SnapshotStateMap()
        """)
        project.source("main", "SnapshotStubs", """
            package androidx.compose.runtime.snapshots

            class SnapshotStateList<T> : MutableList<T> by mutableListOf()
            class SnapshotStateMap<K, V> : MutableMap<K, V> by mutableMapOf()
        """)
    }

    private fun layoutStubs() {
        project.source("main", "UiStubs", """
            package androidx.compose.ui

            interface Modifier {
                companion object : Modifier
            }
        """)
        project.source("main", "LayoutStubs", """
            package androidx.compose.ui.layout

            import androidx.compose.runtime.Composable
            import androidx.compose.ui.Modifier

            class Constraints(val maxWidth: Int = 0)
            interface Measurable { fun measure(constraints: Constraints): Placeable }
            abstract class Placeable {
                val width: Int = 0
                val height: Int = 0
                abstract class PlacementScope {
                    fun Placeable.place(x: Int, y: Int) {}
                }
            }
            interface MeasureResult
            interface MeasureScope {
                fun layout(
                    width: Int,
                    height: Int,
                    placementBlock: Placeable.PlacementScope.() -> Unit,
                ): MeasureResult = object : MeasureResult {}
            }
            interface SubcomposeMeasureScope : MeasureScope {
                fun subcompose(slotId: Any?, content: @Composable () -> Unit): List<Measurable> = emptyList()
            }
            fun interface MeasurePolicy {
                fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult
            }

            @Composable
            fun Layout(
                content: @Composable () -> Unit,
                modifier: Modifier = Modifier,
                measurePolicy: MeasurePolicy,
            ) {}

            @Composable
            fun SubcomposeLayout(
                modifier: Modifier = Modifier,
                measurePolicy: SubcomposeMeasureScope.(Constraints) -> MeasureResult,
            ) {}

            fun Modifier.layout(
                measure: MeasureScope.(Measurable, Constraints) -> MeasureResult,
            ): Modifier = this

            fun Modifier.onPlaced(onPlaced: (Int) -> Unit): Modifier = this
            fun Modifier.onSizeChanged(onSizeChanged: (Int) -> Unit): Modifier = this
        """)
    }
}

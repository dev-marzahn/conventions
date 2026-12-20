package dev.marzahn.conventions.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class FreshRememberKeyTest {
    @get:Rule val project = TemporaryFolder()

    @Test
    fun `fresh non-structural keys are reported while structural and remembered keys stay silent`() {
        composeStubs()
        typesSource()
        flaggedKeysSource()
        silentKeysSource()

        assertEquals(
            listOf(
                "val r1 = remember(panel) { panel.onClose }",
                "val r2 = remember(built) { built.onClick }",
                "val r3 = remember(factoryBuilt) { factoryBuilt.onClick }",
                "val r3b = remember(blockFactoryBuilt) { blockFactoryBuilt.onClick }",
                "val r4 = remember(aliased) { aliased.onClick }",
                "val r5 = remember(applied) { applied.onClick }",
                "val r6 = remember(ActionHolder {}) { 1 }",
                "val r7 = memo(anon) { 2 }",
                "val r8 = remember(1, panel, 2, 3) { 3 }",
                "LaunchedEffect(panel) { }",
                "LaunchedEffect(ActionHolder {}) { }",
            ),
            project.findings("FreshRememberKey", Unit::class.java),
        )
    }

    private fun typesSource() {
        project.source("main", "KeyTypes", """
            package app

            import androidx.compose.runtime.Composable
            import androidx.compose.runtime.remember

            class ActionHolder(val onClick: () -> Unit)
            class PanelActions(val onClose: () -> Unit)
            class ChatScreenActions(val panel: (Boolean) -> PanelActions)
            data class UiKey(val id: Int)
            enum class Mode { A, B }
            @JvmInline value class UserId(val raw: Int)
            object SingletonKey
            class CustomEquals(val id: Int) {
                override fun equals(other: Any?): Boolean = other is CustomEquals && id == other.id
                override fun hashCode(): Int = id
            }
            interface Callback { fun run() }

            private val cachedHolder = ActionHolder {}
            class Context(private val activity: ActionHolder) {
                fun findActivity(): ActionHolder = activity
            }
            fun createHolder(onClick: () -> Unit) = ActionHolder(onClick)
            fun createHolderBlock(onClick: () -> Unit): ActionHolder {
                return ActionHolder(onClick)
            }
            fun existingHolder(): ActionHolder = cachedHolder
            fun identityHolder(existing: ActionHolder): ActionHolder = existing
            @Composable fun rememberHolder(onClick: () -> Unit): ActionHolder = remember { ActionHolder(onClick) }
            fun setContent(content: @Composable () -> Unit) {}
            fun hostTest() {
                val outside = ActionHolder {}
                setContent {
                    androidx.compose.runtime.LaunchedEffect(outside) {}
                }
            }
        """)
    }

    private fun flaggedKeysSource() {
        project.source("main", "FlaggedRememberKeys", """
            package app

            import androidx.compose.runtime.Composable
            import androidx.compose.runtime.LaunchedEffect
            import androidx.compose.runtime.remember
            import androidx.compose.runtime.remember as memo

            @Composable
            fun FlaggedScreen(actions: ChatScreenActions, standing: Boolean) {
                val panel = actions.panel(standing)
                val built = ActionHolder {}
                val factoryBuilt = createHolder {}
                val blockFactoryBuilt = createHolderBlock {}
                val aliased = built
                val applied = ActionHolder {}.apply { }
                val anon = object : Callback { override fun run() {} }

                val r1 = remember(panel) { panel.onClose }
                val r2 = remember(built) { built.onClick }
                val r3 = remember(factoryBuilt) { factoryBuilt.onClick }
                val r3b = remember(blockFactoryBuilt) { blockFactoryBuilt.onClick }
                val r4 = remember(aliased) { aliased.onClick }
                val r5 = remember(applied) { applied.onClick }
                val r6 = remember(ActionHolder {}) { 1 }
                val r7 = memo(anon) { 2 }
                val r8 = remember(1, panel, 2, 3) { 3 }
                LaunchedEffect(panel) { }
                LaunchedEffect(ActionHolder {}) { }
            }
        """)
    }

    private fun silentKeysSource() {
        project.source("main", "SilentRememberKeys", """
            package app

            import androidx.compose.runtime.Composable
            import androidx.compose.runtime.LaunchedEffect
            import androidx.compose.runtime.remember

            @Composable
            fun SilentScreen(
                existing: ActionHolder,
                context: Context,
                standing: Boolean,
                id: Int,
                items: List<ActionHolder>,
            ) {
                val remembered = remember { ActionHolder {} }
                val composableBuilt = rememberHolder {}
                val dataKey = UiKey(id)
                val customEq = CustomEquals(id)
                val fromList = items.first()
                val activity = context.findActivity()
                val cached = existingHolder()
                val sameRef = identityHolder(existing)

                val ok1 = remember(existing) { existing.onClick }
                val ok2 = remember(remembered) { remembered.onClick }
                val ok3 = remember(composableBuilt) { composableBuilt.onClick }
                val ok4 = remember(dataKey) { dataKey.id }
                val ok5 = remember(UiKey(id)) { id }
                val ok6 = remember(id) { id }
                val ok7 = remember("key") { 1 }
                val ok8 = remember(Mode.A) { 1 }
                val ok9 = remember(UserId(id)) { 1 }
                val ok10 = remember(SingletonKey) { 1 }
                val ok11 = remember(customEq) { customEq.id }
                val ok12 = remember(listOf(id)) { 1 }
                val ok13 = remember(fromList) { fromList.onClick }
                val ok14 = remember(existing.takeIf { standing }) { 1 }
                val ok15 = remember(activity) { activity.onClick }
                val ok16 = remember(context.findActivity()) { 1 }
                val ok17 = remember(cached) { cached.onClick }
                val ok18 = remember(sameRef) { sameRef.onClick }
                LaunchedEffect(id, dataKey, remembered, activity) { }
            }
        """)
    }

    private fun composeStubs() {
        project.source("main", "ComposeRememberStubs", """
            package androidx.compose.runtime

            @Target(AnnotationTarget.FUNCTION, AnnotationTarget.TYPE)
            annotation class Composable

            @Composable fun <T> remember(calculation: () -> T): T = calculation()
            @Composable fun <T> remember(key1: Any?, calculation: () -> T): T = calculation()
            @Composable fun <T> remember(key1: Any?, key2: Any?, calculation: () -> T): T = calculation()
            @Composable fun <T> remember(key1: Any?, key2: Any?, key3: Any?, calculation: () -> T): T = calculation()
            @Composable fun <T> remember(vararg keys: Any?, calculation: () -> T): T = calculation()

            @Composable fun LaunchedEffect(key1: Any?, block: suspend () -> Unit) {}
            @Composable fun LaunchedEffect(key1: Any?, key2: Any?, block: suspend () -> Unit) {}
            @Composable fun LaunchedEffect(key1: Any?, key2: Any?, key3: Any?, block: suspend () -> Unit) {}
            @Composable fun LaunchedEffect(vararg keys: Any?, block: suspend () -> Unit) {}
        """)
    }
}

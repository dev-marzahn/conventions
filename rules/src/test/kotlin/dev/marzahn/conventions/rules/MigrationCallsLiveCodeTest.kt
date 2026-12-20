package dev.marzahn.conventions.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class MigrationCallsLiveCodeTest {
    @get:Rule val project = TemporaryFolder()

    @Test
    fun `Room migrations calling live code are reported while same-file, Room, SQLite and stdlib calls stay silent`() {
        roomAndSqliteStubs()
        liveCodeSources()
        flaggedMigrationSources()
        silentMigrationSources()

        assertEquals(
            listOf(
                "val indirect = nameSortKey(raw)",
                "val helperProp = normaliseTagName(raw)",
                "val helperInit = nameSortKey(raw)",
                "val defaultCtorProp = normaliseTagName(\"default-ctor\")",
                "class BodylessDefaultMigration(val sql: String = normaliseTagName(\"default\")) : Migration(24, 25)",
                "class SupertypeArgMigration : LabelledMigration(25, 26, normaliseTagName(\"super\"))",
                "val FactoryLambdaMigration = Migration(1, 2) { db -> db.execSQL(normaliseTagName(\"factory\")) }",
                "val FactoryLiveRefMigration = Migration(2, 3, ::liveMigrate)",
                "val factoryHelperLive = normaliseTagName(\"factory-helper\")",
                "val trimmed = normaliseTagName(raw)",
                "val kept = CardJsonReader.keptFields(trimmed)",
                "val decoded = kept.decodedOrNull()",
                "val samePkg = samePackageLiveHelper(decoded)",
                "val record = LiveRecord(samePkg)",
                "val mapped = listOf(raw).map(::normaliseTagName)",
                "val javaxThirdParty = ExternalParser.parse(raw)",
                "val infixShorthand = raw normaliseWith \"en\"",
                "val infixExplicit = raw.normaliseWith(\"en\")",
                "val indexedShorthand = liveLookup[raw]",
                "val indexedExplicit = liveLookup.get(raw)",
                "liveLookup[raw] = \"v\"",
                "val plusShorthand = liveLookup + raw",
                "val unaryShorthand = -liveLookup",
                "val subclassLive = normaliseTagName(raw)",
                "val classLive = normaliseTagName(raw)",
            ),
            project.findings("MigrationCallsLiveCode", Unit::class.java),
        )
    }

    @Test
    fun `configured migration base classes and functions are checked while unconfigured ones stay silent`() {
        roomAndSqliteStubs()
        liveCodeSources()
        customMigrationSource()

        val overrideConfig = project.newFile("custom-migrations.yml").apply {
            writeText(
                """
                conventions:
                  MigrationCallsLiveCode:
                    active: true
                    migrationBaseClasses:
                      - 'app.db.CustomMigration'
                      - 'app.db.StandaloneMigration'
                    migrationFunctions:
                      - 'app.db.migrateStandalone'
                      - 'app.db.migrateWithDefault'
                      - 'app.db.Migrator.migrateMember'
                """.trimIndent(),
            )
        }

        assertEquals(
            listOf(
                "val bad = normaliseTagName(\"x\")",
                "val badStandalone = normaliseTagName(\"z\")",
                "val badRoom = normaliseTagName(\"room\")",
                "val badFn = normaliseTagName(raw)",
                "fun migrateWithDefault(sql: String = normaliseTagName(\"param\")) {",
                "val badMemberFn = normaliseTagName(raw)",
            ),
            project.findings("MigrationCallsLiveCode", Unit::class.java, overrides = overrideConfig),
        )
    }

    private fun customMigrationSource() {
        project.source("main", "CustomMigrations", """
            package app.db

            import androidx.room.migration.Migration
            import androidx.sqlite.SQLiteConnection
            import app.tags.normaliseTagName

            abstract class CustomMigration {
                abstract fun run()
            }

            class CustomV1ToV2 : CustomMigration() {
                override fun run() {
                    val bad = normaliseTagName("x")
                    val ok = localCustomHelper("y")
                    println(bad + ok)
                }
            }

            class StandaloneMigration {
                fun apply() {
                    val badStandalone = normaliseTagName("z")
                    println(badStandalone)
                }
            }

            class RoomAlongsideCustom : Migration(1, 2) {
                override fun migrate(connection: SQLiteConnection) {
                    val badRoom = normaliseTagName("room")
                    println(badRoom)
                }
            }

            fun migrateStandalone(raw: String): String {
                val badFn = normaliseTagName(raw)
                return badFn
            }

            fun migrateWithDefault(sql: String = normaliseTagName("param")) {
                println(sql)
            }

            object Migrator {
                fun migrateMember(raw: String): String {
                    val badMemberFn = normaliseTagName(raw)
                    return badMemberFn
                }
            }

            fun regularFunction(raw: String): String = normaliseTagName(raw)

            private fun localCustomHelper(raw: String): String = raw.trim()
        """)
        otherPackageSameShortNameSource()
    }

    private fun otherPackageSameShortNameSource() {
        project.source("main", "OtherPackageSameShortName", """
            package app.other

            import app.tags.normaliseTagName

            fun migrateStandalone(raw: String): String = normaliseTagName(raw)
        """)
    }

    private fun roomAndSqliteStubs() {
        project.source("main", "RoomSqliteStubs", """
            package androidx.sqlite

            interface SQLiteStatement : AutoCloseable {
                fun step(): Boolean
                fun getText(index: Int): String
                fun bindText(index: Int, value: String)
                override fun close()
            }

            interface SQLiteConnection {
                fun prepare(sql: String): SQLiteStatement
            }

            fun SQLiteConnection.execSQL(sql: String) {}
        """)
        project.source("main", "SupportSqliteStub", """
            package androidx.sqlite.db

            interface SupportSQLiteDatabase {
                fun execSQL(sql: String)
            }
        """)
        project.source("main", "RoomMigrationStub", """
            package androidx.room.migration

            import androidx.sqlite.SQLiteConnection
            import androidx.sqlite.db.SupportSQLiteDatabase

            abstract class Migration(val startVersion: Int, val endVersion: Int) {
                open fun migrate(connection: SQLiteConnection) {}
            }

            fun Migration(
                startVersion: Int,
                endVersion: Int,
                migrate: (SupportSQLiteDatabase) -> Unit,
            ): Migration = object : Migration(startVersion, endVersion) {}
        """)
        project.source("main", "RoomUtilStub", """
            package androidx.room.util

            object TableInfo {
                fun read(name: String): String = name
            }
        """)
        androidDbStubs()
    }

    private fun androidDbStubs() {
        project.source("main", "AndroidDbStubs", """
            package android.database

            interface Cursor {
                fun getString(columnIndex: Int): String
            }
        """)
        project.source("main", "ContentValuesStub", """
            package android.content

            class ContentValues {
                fun put(key: String, value: String) {}
            }
        """)
    }

    private fun liveCodeSources() {
        project.source("main", "LiveTags", """
            package app.tags

            import androidx.sqlite.db.SupportSQLiteDatabase

            fun normaliseTagName(raw: String): String = raw.trim()

            infix fun String.normaliseWith(locale: String): String = this + locale

            object CardJsonReader {
                fun keptFields(raw: String): String = raw
            }

            fun String.decodedOrNull(): String = this

            class LiveRecord(val value: String)

            class LiveLookup {
                operator fun get(key: String): String = key
                operator fun set(key: String, value: String) {}
                operator fun plus(other: String): String = other
                operator fun unaryMinus(): String = ""
            }

            val liveLookup = LiveLookup()

            fun liveMigrate(db: SupportSQLiteDatabase) {
                db.execSQL("SELECT 1")
            }
        """)
        project.source("main", "ThirdPartyJavax", """
            package javax.custom

            object ExternalParser {
                fun parse(raw: String): String = raw
            }
        """)
        project.source("main", "UnrelatedMigrationFactory", """
            package app.other

            import androidx.sqlite.db.SupportSQLiteDatabase

            fun Migration(startVersion: Int, endVersion: Int, migrate: (SupportSQLiteDatabase) -> Unit): Int =
                startVersion + endVersion
        """)
        project.source("main", "SamePackageLive", """
            package app.storage

            fun samePackageLiveHelper(raw: String): String = raw
            fun nameSortKey(raw: String): String = raw.lowercase()
        """)
    }

    private fun flaggedMigrationSources() {
        flaggedObjectMigrationSource()
        flaggedAnonymousAndSubclassMigrationSources()
        flaggedBodylessAndFactoryMigrationSources()
    }

    private fun flaggedObjectMigrationSource() {
        project.source("main", "FlaggedObjectMigration", """
            package app.storage

            import androidx.room.migration.Migration
            import androidx.sqlite.SQLiteConnection
            import androidx.sqlite.execSQL
            import app.tags.CardJsonReader
            import app.tags.LiveRecord
            import app.tags.decodedOrNull
            import app.tags.liveLookup
            import app.tags.normaliseTagName
            import app.tags.normaliseWith
            import javax.custom.ExternalParser

            internal object AddTags : Migration(19, 20) {
                override fun migrate(connection: SQLiteConnection) {
                    connection.execSQL("CREATE TABLE tags (name TEXT)")
                    val raw = "tag"
                    val trimmed = normaliseTagName(raw)
                    val kept = CardJsonReader.keptFields(trimmed)
                    val decoded = kept.decodedOrNull()
                    val samePkg = samePackageLiveHelper(decoded)
                    val record = LiveRecord(samePkg)
                    val mapped = listOf(raw).map(::normaliseTagName)
                    val javaxThirdParty = ExternalParser.parse(raw)
                    val infixShorthand = raw normaliseWith "en"
                    val infixExplicit = raw.normaliseWith("en")
                    val indexedShorthand = liveLookup[raw]
                    val indexedExplicit = liveLookup.get(raw)
                    liveLookup[raw] = "v"
                    val plusShorthand = liveLookup + raw
                    val unaryShorthand = -liveLookup
                    println(
                        record.value + mapped.size + javaxThirdParty + infixShorthand + infixExplicit +
                            indexedShorthand + indexedExplicit + plusShorthand + unaryShorthand,
                    )
                }
            }
        """)
    }

    private fun flaggedBodylessAndFactoryMigrationSources() {
        project.source("main", "FlaggedBodylessMigration", """
            package app.storage

            import androidx.room.migration.Migration
            import app.tags.normaliseTagName

            abstract class LabelledMigration(from: Int, to: Int, val label: String) : Migration(from, to)

            class BodylessDefaultMigration(val sql: String = normaliseTagName("default")) : Migration(24, 25)

            class SupertypeArgMigration : LabelledMigration(25, 26, normaliseTagName("super"))
        """)
        project.source("main", "FlaggedFactoryLambdaOnly", """
            package app.storage

            import androidx.room.migration.Migration
            import app.tags.normaliseTagName

            val FactoryLambdaMigration = Migration(1, 2) { db -> db.execSQL(normaliseTagName("factory")) }
        """)
        project.source("main", "FlaggedFactoryReferenceOnly", """
            package app.storage

            import androidx.room.migration.Migration
            import androidx.sqlite.db.SupportSQLiteDatabase
            import app.tags.liveMigrate
            import app.tags.normaliseTagName

            val FactoryLiveRefMigration = Migration(2, 3, ::liveMigrate)

            val FactoryHelperRefMigration = Migration(3, 4, ::sameFileFactoryHelper)

            private fun sameFileFactoryHelper(db: SupportSQLiteDatabase) {
                val factoryHelperLive = normaliseTagName("factory-helper")
                db.execSQL(factoryHelperLive)
            }
        """)
    }

    private fun flaggedAnonymousAndSubclassMigrationSources() {
        project.source("main", "FlaggedAnonymousAndHelperMigration", """
            package app.storage

            import androidx.room.migration.Migration
            import androidx.sqlite.SQLiteConnection
            import app.tags.normaliseTagName

            private fun backfillSortKey(raw: String): String {
                val indirect = nameSortKey(raw)
                return indirect
            }

            private class SameFileHelperClass(raw: String) {
                val helperProp = normaliseTagName(raw)

                init {
                    val helperInit = nameSortKey(raw)
                    println(helperInit)
                }
            }

            private class SameFileDefaultCtorHelper {
                val defaultCtorProp = normaliseTagName("default-ctor")
            }

            internal val AddSearch = object : Migration(20, 21) {
                override fun migrate(connection: SQLiteConnection) {
                    backfillSortKey("x")
                    println(SameFileHelperClass("y").helperProp + SameFileDefaultCtorHelper().defaultCtorProp)
                }
            }
        """)
        project.source("main", "FlaggedSubclassMigration", """
            package app.storage

            import androidx.room.migration.Migration
            import androidx.sqlite.SQLiteConnection
            import app.tags.normaliseTagName

            abstract class AppMigration(from: Int, to: Int) : Migration(from, to)

            class TransitiveMigration : AppMigration(21, 22) {
                override fun migrate(connection: SQLiteConnection) {
                    val raw = "x"
                    val subclassLive = normaliseTagName(raw)
                    println(subclassLive)
                }
            }

            class ClassMigration : Migration(22, 23) {
                override fun migrate(connection: SQLiteConnection) {
                    val raw = "y"
                    val classLive = normaliseTagName(raw)
                    println(classLive)
                }
            }
        """)
    }

    private fun silentMigrationSources() {
        project.source("main", "SilentMigration", """
            package app.storage

            import android.content.ContentValues
            import android.database.Cursor
            import androidx.room.migration.Migration
            import androidx.room.util.TableInfo
            import androidx.sqlite.SQLiteConnection
            import androidx.sqlite.execSQL
            import app.tags.normaliseTagName
            import java.util.Locale
            import javax.swing.SwingUtilities
            import javax.xml.parsers.DocumentBuilderFactory

            private class RowSnapshot(val name: String)
            private fun cleanInFile(raw: String): String = raw.trim().lowercase(Locale.ROOT)
            internal object CleanMigration : Migration(1, 2) {
                private val statements = listOf("CREATE TABLE items (name TEXT)")
                override fun migrate(connection: SQLiteConnection) {
                    statements.forEach(connection::execSQL)
                    val info = TableInfo.read("items")
                    val values = ContentValues()
                    values.put("name", info)
                    val xmlFactory = DocumentBuilderFactory.newInstance()
                    val onEdt = SwingUtilities.isEventDispatchThread()
                    val first = statements[0]
                    val pairs = mutableMapOf("a" to "b")
                    pairs["k"] = first + xmlFactory.javaClass.simpleName + onEdt
                    var count = if ("k" in pairs) 1 else 0
                    count++
                    count += 1
                    val negated = -count
                    val sb = StringBuilder()
                    connection.prepare("SELECT name FROM items").use { stmt ->
                        while (stmt.step()) {
                            val snapshot = RowSnapshot(cleanInFile(stmt.getText(0)))
                            sb.append(formatLocal(snapshot.name))
                        }
                    }
                    fun nestedLocal(s: String) = s.trim()
                    println(nestedLocal(sb.toString()) + negated)
                }
                private fun readCursor(cursor: Cursor): String = cursor.getString(0)
                private fun formatLocal(name: String): String = name.uppercase(Locale.ROOT)
            }
            val CleanFactoryMigration = Migration(1, 2) { db -> db.execSQL(cleanInFile("SELECT 1")) }
            fun nonMigrationInSameFile(raw: String): String = normaliseTagName(raw)
            private class UnusedSameFileClass { val unused = normaliseTagName("unused") }
        """)
        silentUnrelatedAndTestSources()
    }

    private fun silentUnrelatedAndTestSources() {
        project.source("main", "SilentUnrelatedFactory", """
            package app.storage

            import app.other.Migration
            import app.tags.normaliseTagName

            val UnrelatedFactoryCall = Migration(1, 2) { db ->
                db.execSQL(normaliseTagName("unrelated"))
            }
        """)
        project.source("test", "MigrationInTestSource", """
            package app.storage

            import androidx.room.migration.Migration
            import androidx.sqlite.SQLiteConnection
            import app.tags.normaliseTagName

            object TestOnlyMigration : Migration(1, 2) {
                override fun migrate(connection: SQLiteConnection) {
                    normaliseTagName("test")
                }
            }
        """)
    }
}

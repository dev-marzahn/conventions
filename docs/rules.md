# Detekt rules

The rules artifact holds one rule set, `conventions`.

## Turning the rules on

With [conventions.detekt](quality.md#detekt), run `check`. If you also apply
[conventions.test-tiers](quality.md#test-tiers), you can run `fastCheck` instead.
Findings in Android device tests show in [`detektNonDebug`](quality.md#which-tasks-run-where), not in `check`.
The [shared config](../plugins/src/main/resources/dev/marzahn/conventions/gradle/detekt.yml)
enables the `conventions` rules below except `NewApi`. See [the API-level rule](quality.md#the-api-level-rule)
for Android variants.

Without the convention plugin, add the artifact to detekt's plugins at the tag the consumer pins:

```kotlin
dependencies {
    detektPlugins("com.github.dev-marzahn.conventions:rules:X.Y.Z")
}
```

Set `active: true` on `conventions` and on each rule you want under it, as in the
[NewApi config](#config). Run a task with type resolution, such as `detektDebug`.
The plain `detekt` task runs without types and reports none of the `conventions` findings.
Unless a section lists other keys, the rule has no other setting for you to change.

## Which files are tests

`RestatedDesignValue`, `MeasuredTimeAssertion` and `RealTimeWait` check only tests. `RunBlockingOutsideMain`,
`MigrationCallsLiveCode` and the shared config's [`ForbiddenMethodCall`](#style--forbiddenmethodcall) leave tests out.

With [conventions.detekt](quality.md#detekt), you set nothing: the plugin reads the source folders of the module's
Gradle source sets. A source set holds tests if its name is `test`, starts with `test` or `androidTest` and a capital
letter, or ends in `Test`: `jvmTest`, `testFixtures`, `androidTestDebug`. Its folders can have any name, such as
`test@jvm`. A folder that main code uses, alone or shared with tests, counts as tests only if its folder under `src`
has such a name, as in `src/sharedTest/kotlin`.

Without the plugin, a file is a test if its folder under `src` has such a name, as in `src/jvmTest/kotlin`. If your
folders are named differently, list them in detekt's config:

```yaml
conventions:
  mainSourceRoots: ['shared/src', 'shared/src@jvm']
  testSourceRoots: ['shared/test', 'shared/test@jvm', 'shared/deviceTest/src']
```

| Key | Value |
| --- | --- |
| `testSourceRoots` | The folders that hold tests |
| `mainSourceRoots` | The folders that hold app code, whatever their name. They keep a package named `test`, as in `shared/src/test/Client.kt`, from being taken for tests |

Write the paths relative to detekt's base path, which is the root project's folder in Gradle. If one listed folder is
inside another, the inner one counts. A folder in both lists holds tests. A file outside every listed folder is judged
by its folder name.

The plugin writes both lists to `build/conventions/detekt/source-roots.yml` in each module. A list in your own config
replaces the plugin's list of the same name. To move a folder from one list to the other, set both.

`ForbiddenMethodCall` is detekt's own rule and doesn't read the lists. The plugin writes its `excludes` to the same
file. Without the plugin, set them yourself, for example `excludes: ['./shared/test/**']`. An exclude covers the whole
folder, so this rule also skips an app folder inside a test folder.

## `conventions` / `UnresolvedCode`

Rules that need types can miss findings in code that detekt can't resolve. This rule reports each
compiler error in detekt's analysis at its place in the file, with the compiler's name and message
for it:

```text
detekt can't resolve this code: UNRESOLVED_REFERENCE: Unresolved reference 'serializer'.
```

Compiler warnings pass, as do errors that the source suppresses for the compiler, for example with
`@Suppress("UNRESOLVED_REFERENCE")`. One cause can give several findings: after a call that detekt
can't resolve, code that uses the result can get errors such as `CANNOT_INFER_PARAMETER_TYPE`.

`PRE_RELEASE_CLASS` passes too. The compiler marks the classes of a module as pre-release when its
language version or a language feature isn't stable yet. Detekt still resolves them.

Code that compiles can still report, because detekt's analysis differs from the compiler's: it lacks
[generated code from compiler plugins](#generated-serializers), and it
[mixes the source sets of a KMP module](#expect-and-actual).

`check` and `fastCheck` run this rule, as does [`detektNonDebug`](quality.md#which-tasks-run-where) on the code
it analyses. [`affectedCheck` doesn't](quality.md#detekt-on-the-changed-files).

### Generated serializers

Detekt runs no compiler plugins ([detekt#7531](https://github.com/detekt/detekt/issues/7531)), so the
`serializer()` that the serialization plugin generates doesn't exist in its analysis. For a
`@Serializable` class `Note` in the same module, `Note.serializer()` reports. Replace it with the
library function `serializer<Note>()`:

```kotlin
import kotlinx.serialization.serializer

val noteSerializer = serializer<Note>()
```

### `expect` and `actual`

Detekt analyses all source sets of a KMP compilation as one module
([detekt#9602](https://github.com/detekt/detekt/issues/9602)), so correct `expect`/`actual` pairs get
compiler errors. Until that issue is fixed, the rule skips two errors by name:
`EXPECT_AND_ACTUAL_IN_THE_SAME_MODULE` and `ACTUAL_WITHOUT_EXPECT`.

Code that uses an `actual` class or enum can get other errors from the same mix. Until the fix, the
rule checks a file with such errors again, with the two sides apart:

- It checks an `expect` declaration without its `actual`.
- It checks all other code against the `actual`, with the default arguments that the `expect` declares.

It reports only the errors that remain. A call to a member that only the `actual` class has passes, as
does a `when` without `else` that covers every entry of an `actual` enum. `Note.serializer()` inside an
`actual` class still reports.

The rule pairs functions by name and number of parameters. If several overloads match, it compares
their receiver and parameter types as written. A type spelled differently on the two sides, for
example through an import alias, can then make correct code report.

The other typed rules see the mixed source sets and can miss findings in code that this rule lets pass.
Detekt's own line `There were N compiler errors found during analysis` counts the skipped errors too.

### Code you can't rewrite

Record the findings in [a baseline](quality.md#existing-findings), or turn the rule off in
[your detekt config](quality.md#settings-and-config-files):

```yaml
conventions:
  UnresolvedCode:
    active: false
```

Either way, the other typed rules can still miss findings in that code.

## `conventions` / `RestatedDesignValue`

In [tests](#which-files-are-tests), check the expected side of Kotlin test
and JUnit 4 `assertEquals`, and AssertJ and Truth `isEqualTo` chains. For example,
`assertEquals(12.dp, width)` repeats the design. `assertEquals(Dimens.padding, width)`
reads it back from production. Neither checks how the layout behaves.

The rule reports:

- Numeric literals with `dp`, `sp`, `em` or `px`, and `Color` calls with a hex literal or
  three or four numeric literals.
- Production `val` properties with a default getter at top level or on an object, including a
  companion, of type `Dp`, `TextUnit`, `Color` or `Px`.
- `Int`, `Long`, `UInt` or `ULong` properties of that form for pixels or packed colours.
  For pixels the last property word must be `px`. For colours the initializer must be a direct
  six- or eight-digit hex literal and the property or owner name must contain a word from
  `palette`, `color`, `colors`, `colour`, `colours`, `argb`, `rgb`. Words split on underscores
  and camel case, ignoring case. Aliases, computed colours and other names can escape this check.
- Numeric literals, literal durations (`milliseconds`, `seconds`, `microseconds`, `nanoseconds`,
  `minutes`) and production `Duration` or integer properties against a motion time. The actual
  name, receiver name or receiver type must include `animation`, `animate`, `animated`,
  `transition`, `layout`, `tween`, `fade`, `spring` or `motion` as a word. The actual must be a
  `Duration` or an `Int`, `Long`, `Float` or `Double` whose name ends in the word `ms`, `millis`,
  `milliseconds`, `duration`, `seconds` or `nanos`.

For example, `assertEquals(300, transition.durationMillis)` reports, while `assertEquals(300, count)`
and `assertEquals(1.seconds, network.timeout)` pass. Test fixtures, mutable properties, custom getters
and expressions such as `assertEquals(Dimens.padding + gap, width)` also pass.

## `conventions` / `MeasuredTimeAssertion`

A test that asserts on measured time fails on a slow machine and doesn't check what the code did.
In test sources, `assertTrue(measureTime { engine.run(script) } < 5.seconds)` reports.
`assertEquals(ScriptResult.OutOfTime, engine.run(script))` passes.

The rule checks Kotlin test, JUnit 4 and JUnit 5 assertions, AssertJ and Truth chains, and `assert`,
`check` and `require`. It reports a duration from:

- `measureTime`, `measureTimedValue`, `measureNanoTime` or `measureTimeMillis`;
- `elapsedNow()` on a mark from `TimeSource.Monotonic`;
- the difference between two such marks, or two readings of `System.nanoTime()`,
  `System.currentTimeMillis()` or Android's `SystemClock`.

It follows the duration through local `val`s, arithmetic and scope functions such as `let`. It doesn't
follow a `var`, a property, a collection or a function of yours that takes or returns the duration, so
`samples.max() < 5.seconds`, `isQuick(took)` and `timed() < 5.seconds` pass. Differences of
`Clock.System.now()` also pass.

A time that you only log or put in the failure message passes, as does a duration that the code under
test returns.

Assert the result instead. If the code itself depends on time, pass it a `TimeSource` and use a
`TestTimeSource` in the test. To track speed, log the time in a benchmark.

## `conventions` / `RealTimeWait`

A test that waits on the real clock is slow, and its result depends on the machine. In test sources
the rule reports:

- `Thread.sleep`, `TimeUnit.sleep` and `SystemClock.sleep`, even inside `runTest`.
- `delay` in `runBlocking` or on a real dispatcher, such as `withContext(Dispatchers.Default)` inside
  `runTest`.
- `withTimeoutOrNull` in real time when the test expects the timeout or ignores the result, as in
  `assertNull(withTimeoutOrNull(100) { saved.first() })`.
- A `while` or `do` loop whose condition reads the real clock, as in
  `while (!mark.hasPassedNow()) engine.load()`.
- A `while` or `do` loop that yields, sleeps or delays and checks a real deadline in its body, as in
  `while (!isSaved()) { if (mark.hasPassedNow()) break; Thread.yield() }`.
- A `while` or `do` loop that yields, sleeps or delays inside a real timeout, as in
  `withTimeout(5.seconds) { while (!isSaved()) delay(10) }`.

Wait for a signal instead: a `Flow`, a latch, a future or Compose's `waitUntil`. A timeout that only
stops a hung test is fine: `withTimeout(5.seconds) { saved.first { it } }` passes, as does
`withTimeoutOrNull(5.seconds) { saved.first { it } } ?: error("not saved")`. For delays, use `runTest`,
where `delay` and timeouts run in virtual time. To show that nothing happened, let the work finish,
then assert the state.

A deadline checked only in the body passes if the loop has no pause:
`while (true) { if (mark.hasPassedNow()) break; engine.load() }`.

Inside a real timeout, a loop that yields passes when it is bounded by a count, empties a collection,
or waits on a latch, future or channel. A count kept in an `AtomicInteger` doesn't qualify. The loop
also passes when it calls another suspend function outside its exit checks, which can hide real
polling: `while (!isSaved()) { refresh(); yield() }` passes if `refresh` suspends. A sleep or real
`delay` in any of these loops still reports.

The rule skips a wait when it can't tell which clock applies. `suspend fun settle() = delay(100)`
passes even if a test calls it from `runBlocking`, as does a `delay` inside your own wrapper around
`runBlocking`. It also misses a deadline hidden in a helper such as `isLate()`, `Thread::sleep` passed
as a reference and `assertFailsWith<TimeoutCancellationException>`.

## `conventions` / `FallbackWithoutCause`

Keep the exception when you supply a fallback. For example, `names.catch { emit("none") }`
drops the cause. `names.catch { cause -> log(cause); emit("none") }` keeps it.

- In `Flow.catch`, `emit` and `emitAll` count only when you use the caught flow's collector
  implicitly or through an explicit `this` that refers to it. The rule skips collector aliases
  such as `val sink = this; sink.emit("none")` and emissions to a different collector.
- Directly after Kotlin `runCatching`, `getOrNull()` and `getOrDefault(...)` report, as does
  `getOrElse` with a handler that ignores the cause. The rule doesn't trace a stored `Result`.
- `fallbackFunctions` takes a list of fully qualified helper names (default `[]`). With
  `fallbackFunctions: ['app.failingAs']`, a call to that helper without an exception handler
  also reports.

In a lambda or anonymous function, a reference to the exception parameter suffices.
The rule assumes a handler passed by reference or as a stored value uses the cause.

For `try`/`catch`, the shared config enables detekt's `exceptions` / `SwallowedException`.
For example, `catch (swallowed: IllegalStateException) { 0 }` reports under that rule alone.
`catch (logged: IllegalStateException) { log(logged); 0 }` passes, as does rethrowing the exception.

## `conventions` / `RunBlockingOutsideMain`

`fun load() = runBlocking { delay(2) }` reports in production when the call resolves to
`kotlinx.coroutines.runBlocking`. Test sources and a top-level `fun main() = runBlocking { delay(1) }`
pass. The rule checks the outermost named function. In an object or companion object, `main` needs
`@JvmStatic` and one `Array<String>` or `vararg String` parameter. An instance method named `main`
doesn't qualify.

## `style` / `ForbiddenMethodCall`

The shared config enables this built-in rule for Ktor calls that read a whole response or channel:

| Receiver | Reports | Bounded alternative |
| --- | --- | --- |
| `HttpResponse` | `bodyAsText`, `bodyAsBytes`, `readRawBytes`, `readBytes()` | `response.readBytes(16)` for a count of 16 bytes |
| `ByteReadChannel` | `toByteArray()`, `readRemaining()`, `readBuffer()` | `response.bodyAsChannel().readBuffer(MAX.toInt())` with a byte limit |

The `methods` list selects the signatures above. The plugin sets `excludes` so that the rule skips
[tests](#which-files-are-tests). A package named `test` in app code doesn't exempt a call. If you set `excludes` in
your own config, yours replace the plugin's.

## `conventions` / `StateWrittenDuringLayout`

In files with an `androidx.compose.ui` package or import, the rule checks functions and lambda
arguments with a `MeasureScope` or `Placeable.PlacementScope` receiver, including subtypes.
Within those scopes, it follows lambdas passed to inline functions unless the parameter is
`crossinline` or `noinline` or the callback is `suspend` or `@Composable`. It reports:

- Assignments, compound assignments and increments or decrements on `MutableState` values,
  including primitive properties such as `intValue` and delegated `var`s.
- Writes to `SnapshotStateList`, `SnapshotStateMap` and `SnapshotStateSet`, including indexed
  assignments, `+=`, `-=` and mutators such as `clear()`.
- `MutableStateFlow.value` writes, `MutableStateFlow.update`, and `emit` or `tryEmit` on
  `MutableStateFlow` or `MutableSharedFlow`.

For example, `widthState.value = constraints.maxWidth` inside `Modifier.layout` reports.
Reading the state passes, as does `LaunchedEffect(Unit) { widthState.value = 3 }`.
Click handlers, `onPlaced` and `onSizeChanged` callbacks fall outside these scopes. A call to a
helper that writes state outside a layout scope hides the write from the rule.

## `conventions` / `FreshRememberKey`

A fresh object that compares by identity invalidates a `remember` key or restarts a `LaunchedEffect`
on recomposition. For a plain class `ActionHolder` without an `equals` override,
`LaunchedEffect(ActionHolder {}) { }` reports. With `val remembered = remember { ActionHolder {} }`,
`remember(remembered) { remembered.onClick }` passes.

The rule traces local initializers in the same composable to constructors, anonymous objects and
one level of source functions that return such a construction. It assumes a function-typed
`invoke` produces a fresh result, even if the function returns a cached instance.
It doesn't trace a parameter back to the caller that built the key.

Data and value classes, enums, singletons, primitives, strings and classes with an `equals`
override pass. So do results of `@Composable` calls and helpers that return an existing reference.

## `conventions` / `MigrationCallsLiveCode`

Keep a database migration independent of changes to app code. For example, in a Room migration,
`normaliseTagName(raw)` from another app file reports. A top-level helper in the migration file
that uses `raw.trim()` passes. Moving the call to `normaliseTagName` into that helper still reports.

Outside test sources the rule checks Room `Migration` subclasses and objects, including constructor
defaults and superclass arguments, and the `migrate` argument to the Room `Migration` factory.
It follows non-local functions and constructors in the same file, checking the enclosing class
for a constructor. It doesn't follow calls to local declarations. Calls, callable references,
infix calls, operators and indexed access can all reach code outside the file.

Calls to `kotlin.*`, `java.*`, `androidx.sqlite.*`, `androidx.room.*`, `android.database.*` and
`android.content.ContentValues` pass. So do packages that the running JDK's `java.*` modules
export to all modules, including `javax.swing`. A third-party package under `javax` doesn't
qualify by prefix alone.

Both settings take lists of fully qualified names and default to `[]`:

- `migrationBaseClasses: ['app.db.CustomMigration']` checks that class and its subtypes in
  addition to `androidx.room.migration.Migration`.
- `migrationFunctions: ['app.db.migrateStandalone']` checks that function, including its default
  arguments. A function with the same name in another package doesn't match.

## `conventions` / `NewApi`

`NewApi` reports calls and property accesses that require a higher API level than the module's
`minSdk`. It checks both the Android platform database and `@RequiresApi` on a member, accessor
or enclosing class. `@TargetApi` guards a use but imposes no requirement on callers.

For a platform member the finding gives its JVM owner and name, the descriptor for a method or
constructor, and both API levels:

```text
android/app/Activity.setRecentsScreenshotEnabled(Z)V requires API 33 (minSdk 26)
```

### Config

```yaml
conventions:
  active: true
  NewApi:
    active: true
    minSdk: 26
    apiDatabase: '/path/to/sdk/platforms/android-36/data/api-versions.xml'
```

| Key | Value |
| --- | --- |
| `minSdk` | The module's minimum API level, a positive integer |
| `apiDatabase` | The compile SDK's `data/api-versions.xml`, the file that records when each platform class and member was added |

A typed run without a positive `minSdk` or a readable `apiDatabase` fails.
Include the compile SDK's `android.jar` on the analysis classpath: `NewApi` reports
nothing for an unresolved reference.

### What it flags

At `minSdk` 26, an unguarded call to `share()` annotated with `@RequiresApi(33)`
gets a finding that names `share`.

For platform members newer than `minSdk`, the rule checks:

- a call, including a constructor call and a superclass constructor
  (`class P : Device("x")`, `object : Device("x") {}`, `super("x")`);
- an instance field, or a static field the app reads when it runs, such as
  `Build.SOC_MODEL` or the enum entry `Bitmap.CompressFormat.WEBP_LOSSY`;
- a Java getter or setter used as a property: `d.level = 1` checks the
  setter, `d.level++` and `d.level += 1` check both;
- an operator that resolves to a platform method: `d + 2`, `-d`, `d[0]`,
  `d[0] = 2`, `d[0]++`;
- a member of a mapped Kotlin type, checked against its Java class:
  `MutableList.removeFirst()` against `java.util.List`.

`NewApi` distinguishes overloads by their full JVM descriptors. For an
instance method or field, lookup starts at the nearest platform class of the
dispatch receiver. For constructors and static members, it starts at the
declaring class.

If the class declares the signature, `NewApi` uses the later of the class
and member API levels. At `minSdk` 26, `CRC32().update(bytes)` is silent:
`CRC32` declares `update(byte[])` at API 1, even though `Checksum` adds
that default method at API 34.

If the class lacks the signature, `NewApi` follows `extends` and
`implements` links to find the earliest API level at which the class
inherits the member. If the class inherits a method only from a supertype
newer than `minSdk`, `NewApi` flags the unguarded call. Constructors are
never inherited.

A platform constant is never flagged, whatever its API level: a
`static final` primitive or string with a fixed value, such as
`Manifest.permission.POST_NOTIFICATIONS`, `Intent.ACTION_CREATE_NOTE` or
`Build.VERSION_CODES.TIRAMISU`. The compiler copies its value into the app,
so reading it can't crash. An older device may still not know the permission
or action it names.

A static method is checked when its class is outside the `java.*` packages,
such as `Environment.getStorageDirectory()`. A static method of a `java.*`
class is never flagged: the Android build backports many of them, such as
`List.of` and `Math.floorMod`, and the rule can't tell which. For the same
reason, `Build.VERSION.SDK_INT_FULL`, `Build.getMajorSdkVersion()` and
`Build.getMinorSdkVersion()` are never flagged.

Import lines and class references on their own are never flagged.

### What keeps it silent

A guard that proves `Build.VERSION.SDK_INT` is high enough where the
member is used:

- the branch of an `if` or a subject-less `when` whose condition proves
  it, including the `else` of a condition that proves the opposite and a
  `when` entry after entries that rule out lower levels;
- the right side of `&&` whose left side proves it, or of `||` whose left
  side proves the opposite;
- an earlier `if` in an enclosing block that ends in a `return` or `throw`
  below the level: `if (SDK_INT < 33) return`. A call that throws, such as
  `error("…")`, doesn't count;
- `@RequiresApi` (`androidx.annotation`) or `@TargetApi`
  (`android.annotation`) on the enclosing function, class or other
  declaration.

A condition is a comparison of `SDK_INT` with a constant (`>=`, `>`, `<`,
`<=`, `==`, `!=`, either side), combined with `!`, `&&` and `||`. It can
also be:

- a `val` holding a condition, local or not, or a property whose getter
  returns one, as an expression or a single `return`;
- a call to a function annotated `@ChecksSdkIntAtLeast(api = …)`
  (`androidx.annotation`), or
  `@ChecksSdkIntAtLeast(parameter = …)` with a constant argument for that
  parameter.

A `var`, a parameter that shadows `SDK_INT`, or a predicate called with a
non-constant level proves nothing.

For Android Lint's own `NewApi` check, see [where Lint runs](quality.md#android-lint).

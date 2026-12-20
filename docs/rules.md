# Detekt rules

The rules artifact holds one rule set, `conventions`.

## Turning the rules on

Add the artifact to detekt's plugins, at the tag the consumer pins:

```kotlin
dependencies {
    detektPlugins("com.github.dev-marzahn.conventions:rules:X.Y.Z")
}
```

and turn the rule set on in the detekt config.

## `conventions` / `NewApi`

`NewApi` reports uses of members that require a higher API level than the
module's `minSdk`. For Android platform methods, constructors and fields,
the finding gives the JVM owner, member signature and both API levels:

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

A typed run (such as `detektMain`) without a positive `minSdk` or a
readable `apiDatabase` fails rather than checking nothing.

### Type resolution

The rule needs type resolution. Run it from a detekt task that analyses
with the compile classpath, such as `detektMain`; the plain `detekt` task
analyses without types, and the rule reports nothing there. The classpath
must hold the compile SDK's `android.jar`: a reference that doesn't
resolve gets no finding.

### What it flags

For your own code, `NewApi` checks `@RequiresApi` on the member or its
enclosing class and reports the callable by name. For example, an unguarded
call to `share()` annotated with `@RequiresApi(33)` gets a finding at
`minSdk` 26.

For platform members newer than `minSdk`, the rule checks:

- a call, including a constructor call and a superclass constructor
  (`class P : Device("x")`, `object : Device("x") {}`, `super("x")`);
- a field or constant;
- a Java getter or setter used as a property: `d.level = 1` checks the
  setter, `d.level++` and `d.level += 1` check both;
- an operator that resolves to a platform method: `d + 2`, `-d`, `d[0]`,
  `d[0] = 2`, `d[0]++`;
- a member of a mapped Kotlin type, checked against its Java class:
  `MutableList.removeFirst()` against `java.util.List`.

`NewApi` distinguishes overloads by their full JVM descriptors. For a method
or field, lookup starts at the nearest platform class of the dispatch
receiver. For constructors and calls without a receiver, it starts at the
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

Import lines, class references on their own and `Build.VERSION_CODES`
constants are never flagged.

### What keeps it silent

A guard that proves `Build.VERSION.SDK_INT` is high enough where the
member is used:

- the branch of an `if` or a subject-less `when` whose condition proves
  it, including the `else` of a condition that proves the opposite and a
  `when` entry after entries that rule out lower levels;
- the right side of `&&` whose left side proves it, or of `||` whose left
  side proves the opposite;
- an earlier `if` in an enclosing block that returns or throws below the
  level: `if (SDK_INT < 33) return`;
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

Android Lint's own `NewApi` check runs in the release workflow
([workflows](workflows.md)).

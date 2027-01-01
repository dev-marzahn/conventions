# Copy-paste check

The plugin `copy-paste` runs the [copy-paste check](../quality.md#copy-paste-check) in a project built with the
[fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain). It flags repeated blocks of at least
17 Kotlin tokens within a module. It compares the `.kt` files in all of the module's main source folders, of every
platform and Android variant: `src`, `src@android`, `src@release` and so on. It leaves out imports, tests and
generated files.

## Turning it on

List the plugin under `plugins` in `project.yaml`. In this repo's `toolchain/` that is:

```yaml
plugins:
  - //plugins/copy-paste
```

Then enable it in the `module.yaml` of each module it should check:

```yaml
plugins:
  copy-paste: enabled
```

Leave it out of modules with the product `android/test`: their tests are in `src`, so the check would read them.

`./kotlin check` runs it with the other checks, and `./kotlin check copyPaste` runs it alone. It fails on each match
outside the baseline and lists all copies by file and starting line:

```
ERROR: java.lang.IllegalStateException: kmp-library: CPD found 1 new Kotlin duplicates:
32 tokens: src/One.kt:3, src@jvm/Two.kt:3
```

A module without a `.kt` file in its main source folders passes, and the check says that it found nothing to read there.

## The baseline

To accept the existing duplicates, run:

```sh
./kotlin do writeCopyPasteBaseline
```

It replaces `config/cpd/baseline.txt` in every module that enables the plugin. For one module, add `-m <module>`.
Commit the files.

A baseline that Gradle's `cpdBaseline` wrote works unchanged when each Gradle source set moves to its own folder of the
Kotlin Toolchain, such as `src/commonMain/kotlin` to `src` and `src/jvmMain/kotlin` to `src@jvm`. Gradle may write
it before or after the move. The check compares the paths without the source folder they start with:

| Left out of the path | Examples |
| --- | --- |
| A folder of the Kotlin Toolchain | `src`, `src@android`, `src@release` |
| `kotlin` or `java` in a Gradle source set named `main`, `debug`, `release`, `smoke` or `<name>Main` | `src/main/java`, `src/commonMain/kotlin`, `src/release/kotlin` |

So a file's path still matches after a move to another source folder of its module. It no longer matches once the file
is renamed or moved to another package folder.

Which copies form one match depends on the order of the files. A move that changes the order can therefore stop some
entries matching, and the check fails although no code is new. Two moves do that:

- a file moves to another source folder, such as from `src` to `src@jvm`;
- two Gradle folders become one, such as `src/commonMain/kotlin` and `src/jvmSharedMain/kotlin`, or `src/main/java` and
  `src/main/kotlin`, in `src`.

Write the baseline again after such a move.

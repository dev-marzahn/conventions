# Adding the plugins on the Kotlin Toolchain fork

An app built with the [fork of the Kotlin Toolchain](https://github.com/dev-marzahn/kotlin-toolchain) uses the shared
plugins by name and version:

| Plugin | What it does |
| --- | --- |
| `app-version` | [Gives the app its version and signs its release](app-version.md) |
| `copy-paste` | [Flags repeated code](copy-paste.md) |
| `detekt` | [Runs detekt with the shared config and rules](detekt.md) |
| `feature-flags` | [Turns feature flags on by channel](feature-flags.md) |
| `test-tiers` | [Tells fast tests from heavy ones, and runs those a change can reach](test-tiers.md) |

## The version of the fork

A plugin works only with the version of the fork that built it. Each row covers the release it names and all later ones,
until the next row starts:

| From release of this repo | Version of the fork |
| --- | --- |
| `111.0.0` | `100.2.0` |
| `111.2.0` | `100.3.0` |
| `111.3.0` | `100.4.0` |

Releases before `111.0.0` don't have the plugins. With another version of the fork, the build fails:

| Version of the fork | Message |
| --- | --- |
| Older than `100.2.0` | ``Unknown property `publishedPlugins` `` |
| `100.2.0` or newer, but not the one that built the plugin | `was built with version`, with both versions |

`./kotlin --version` prints the version of the fork that the app uses. To change it, name the version from the first
table. For release `111.3.0`, that is:

```sh
./kotlin update --target-version 100.4.0
```

If the app's scripts are JetBrains' own,
[replace them with those of the fork](../catalog.md#on-the-kotlin-toolchain-fork) first.

Renovate moves the release and the fork in [two pull requests](../keeping-up.md#the-renovate-preset). If a release needs
another version of the fork, neither builds alone: put both changes in one pull request.

## Naming them in `project.yaml`

Add an entry for each plugin you want to the `project.yaml` in the app's root, and keep what the file has. If it already
has `publishedPlugins`, add only the entries:

```yaml
publishedPlugins:
  - from: com.github.dev-marzahn.conventions:app-version:X.Y.Z
    repository: https://dev-marzahn.github.io/conventions/maven
  - from: com.github.dev-marzahn.conventions:copy-paste:X.Y.Z
    repository: https://dev-marzahn.github.io/conventions/maven
  - from: com.github.dev-marzahn.conventions:detekt:X.Y.Z
    repository: https://dev-marzahn.github.io/conventions/maven
  - from: com.github.dev-marzahn.conventions:feature-flags:X.Y.Z
    repository: https://dev-marzahn.github.io/conventions/maven
  - from: com.github.dev-marzahn.conventions:test-tiers:X.Y.Z
    repository: https://dev-marzahn.github.io/conventions/maven
```

`X.Y.Z` is the [tag you pin](../../README.md#pinning-a-release). The libraries that the plugins need come from the same
repository and from Maven Central, without another entry.

An app that is a single module may have no `project.yaml`. Create it beside `module.yaml`, with this block as its whole
content.

An entry alone does nothing. Each plugin's page says which modules enable it, under `plugins` in their `module.yaml`. Add
those lines to the `plugins` a module already has.

## Checking their signatures

The key that [checks the catalog](../catalog.md#checking-the-signature) also checks the plugins. With that key in the app's
`trusted-keys`, a build refuses a plugin that isn't signed with it.

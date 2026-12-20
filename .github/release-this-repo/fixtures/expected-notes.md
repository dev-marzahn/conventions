### Gradle plugins

- **Breaking:** Fail the check on copied Kotlin code (#5)
  Run `./gradlew cpdBaseline` and commit each `config/cpd/baseline.txt`.
  See #123 for examples.
  Note: run this per module.
  Then run `./gradlew cpdCheck` to verify.

### Version catalog

- **Breaking:** Require Gradle 9 (#8)
  Run `./gradlew wrapper --gradle-version 9.0`.

### Detekt rules

- **Breaking:** Drop the legacy rule (#6)

### Workflows

- Add a timeout input (#7)

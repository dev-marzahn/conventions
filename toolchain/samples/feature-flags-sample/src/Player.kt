package dev.marzahn.conventions.samples.features

import dev.marzahn.conventions.features.Features
import dev.marzahn.conventions.version.AppVersion

private const val NEW_PLAYER_TITLE = "New player ${AppVersion.NAME}"
private const val OLD_PLAYER_TITLE = "Old player ${AppVersion.NAME}"

fun playerTitle(): String = if (Features.NEW_PLAYER) NEW_PLAYER_TITLE else OLD_PLAYER_TITLE

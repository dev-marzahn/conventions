package dev.marzahn.conventions.samples.version

import dev.marzahn.conventions.version.AppVersion

const val ABOUT = "Sample ${AppVersion.NAME}"

expect val aboutThisPlatform: String

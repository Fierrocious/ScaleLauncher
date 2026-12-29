# Compose build fix

This patch enables Jetpack Compose in the Android app module and adds the Compose
BOM-managed UI, Foundation, Material 3, Runtime, tooling-preview, and Activity
Compose dependencies. It also applies the Kotlin 2.0.21 Compose compiler Gradle
plugin, which is required with Kotlin 2.x.

The supplied GitHub Actions log names `Artwork.kt`, but that file was not present
in the uploaded `ScaleLauncher-2.4.0.zip`. Therefore this ZIP fixes the missing
Compose build configuration indicated by the reported unresolved `androidx.compose`
imports, but it cannot verify or repair any additional symbols used specifically
inside the absent `Artwork.kt`. If the GitHub repository contains that file, keep
it when applying these Gradle changes.

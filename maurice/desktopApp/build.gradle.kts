import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(projects.maurice.shared)
    // Carnet, a section of the app since 7 December 2026.
    implementation(projects.carnet.shared)
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.swing)
    // The Windows title bar in the app's colours (TitleBar.kt).
    implementation(libs.jna)
}

// One version for the app on every platform: the Android app's versionName.
// The installers want MAJOR.MINOR.BUILD in digits, which it is.
val appVersion: String = Regex("""versionName = "(\d+\.\d+\.\d+)"""")
    .find(rootProject.file("maurice/androidApp/build.gradle.kts").readText())
    ?.groupValues?.get(1)
    ?: error("no versionName in maurice/androidApp/build.gradle.kts")

compose.desktop {
    application {
        // The runtime bundled in the installers, and the one `run` uses.
        javaHome = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }
            .get().metadata.installationPath.asFile.absolutePath
        mainClass = "eu.chezmaurice.maurice.MainKt"
        // Told to the household with the device (Settings → My devices).
        jvmArgs("-Dmaurice.version=$appVersion")

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "Maurice"
            // Following a moved household: DNS TXT through JNDI, Ed25519 (core's HouseholdMove).
            modules("java.naming", "jdk.naming.dns", "jdk.crypto.ec")
            windows {
                iconFile.set(project.file("icons/maurice.ico"))
                // Never change it: it is how an installer finds the version
                // already there and replaces it.
                upgradeUuid = "c196adc2-a6cb-4173-b2cb-5bcf6eb03906"
                // In the Start menu, and installed for the member alone: no
                // administrator is asked.
                menu = true
                menuGroup = "Maurice"
                perUserInstall = true
            }
            linux { iconFile.set(project.file("icons/maurice.png")) }
            packageVersion = appVersion
            vendor = "Maurice"
        }
    }
}

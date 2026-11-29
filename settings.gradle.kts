import org.gradle.kotlin.dsl.maven
import org.gradle.kotlin.dsl.repositories

include(":app", ":contract")

// AionLink (GPL-3.0-or-later): car connection modules, built into the "sonda" flavor of :app (AionSonda).
include(":aionlink")
project(":aionlink").projectDir = file("aionlink/app")
for (module in listOf("core", "protocol-api", "protocol-iccoa", "transport-bluetooth", "transport-usb",
        "transport-wifi", "projection", "vehicle-profiles")) {
    include(":$module")
    project(":$module").projectDir = file("aionlink/$module")
}


rootProject.name = "open-headunit"

pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()

        maven {
            url = uri("https://jitpack.io")
        }
    }
}

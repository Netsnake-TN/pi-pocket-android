pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // The Linux engine is consumed as a published AAR so its native binary
        // and JNI bindings version independently of this app.
        maven("https://jitpack.io") {
            content { includeGroup("com.github.Netsnake-TN") }
        }
    }
}
rootProject.name = "pi-pocket-android"
include(":app")

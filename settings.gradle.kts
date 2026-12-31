pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
    resolutionStrategy { eachPlugin {
        val module = when (requested.id.id) {
            "com.android.application" -> "com.android.tools.build:gradle"
            "org.jetbrains.kotlin.android" -> "org.jetbrains.kotlin:kotlin-gradle-plugin"
            "org.jetbrains.kotlin.plugin.compose" -> "org.jetbrains.kotlin:compose-compiler-gradle-plugin"
            else -> null
        }
        if (module != null) useModule("$module:${requested.version}")
    } }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "openworkspace-android"
include(":app")

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Robolectric's Android jars (~150 MB each) come from Google's mirror of Maven Central, which
        // turns GitHub's runners away for them. Only that module; the rest stays on mavenCentral().
        exclusiveContent {
            forRepository {
                maven("https://maven-central.storage-download.googleapis.com/maven2") {
                    name = "MavenCentralGoogleMirror"
                }
            }
            filter { includeModule("org.robolectric", "android-all-instrumented") }
        }
        mavenCentral()
    }
}

rootProject.name = "Sappho"
include(":app")

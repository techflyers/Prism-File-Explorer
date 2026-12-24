pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        maven ("https://jitpack.io")
        maven("https://s01.oss.sonatype.org/content/repositories/snapshots")
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven ("https://jitpack.io")
        maven("https://s01.oss.sonatype.org/content/repositories/snapshots")
    }
}

rootProject.name = "File Explorer"
include(":app")
include(":baselineprofile")
// Folder is camel-cased; case-sensitive file systems (Linux) otherwise see an empty project.
project(":baselineprofile").projectDir = file("baselineProfile")
include(":terminal-emulator")
include(":terminal-view")
include(":proot")
include(":link2symlink")
include(":usb-fs")
include(":apk-editor")
include(":sevenzip")

// Split-ready toggle: extracted plugin repos can pass -PusePublishedPluginApi=true to depend
// on a published com.techflyers.prism:plugin-api artifact instead of the local module.
val usePublishedPluginApi = providers.gradleProperty("usePublishedPluginApi").orNull?.toBoolean() == true
if (!usePublishedPluginApi) {
    include(":plugin-api")
}

// Standalone companion plugin APKs (split-ready monorepo; zero relative imports into :app).
include(":plugins:latex")
include(":plugins:magick")
include(":plugins:vlc")
include(":plugins:office")


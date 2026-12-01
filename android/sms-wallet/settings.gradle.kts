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
        mavenCentral()
    }
}

rootProject.name = "sms-wallet"
include(":app")
// Seeker Playground: our polished MWA test dApp (android/sms-playground)
include(":playground")
project(":playground").projectDir = file("../sms-playground")

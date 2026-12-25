pluginManagement {
  repositories {
    google()
    maven("https://maven-central.storage-download.googleapis.com/maven2")
    mavenCentral()
    gradlePluginPortal()
  }
}
dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    maven("https://maven-central.storage-download.googleapis.com/maven2") {
      content { includeModule("org.robolectric","nativeruntime-dist-compat") }
    }
    mavenCentral()
  }
  versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
}
// Independent build root: never evaluate parent settings or production plugins.
require(providers.gradleProperty("RELAXIA_STAGE_PREVIEW").orElse("false").get()=="true")
require(providers.gradleProperty("RELAXIA_NATIVE_LIVE_POC").orElse("false").get()!="true")
require(providers.gradleProperty("RELAXIA_QA_SIDE_BY_SIDE").orElse("false").get()!="true")
rootProject.name="RelaxiaStagePreview"

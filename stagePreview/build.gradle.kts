plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
}

// Only this allowlisted UI source is shared. Never depend on :app, copy its
// manifests, Kotlin package tree, auth, API clients, SDK, assets, or secrets.
val stageSources = layout.buildDirectory.dir("generated/relaxiaStageSources")
val stageResources = layout.buildDirectory.dir("generated/relaxiaStageResources")
val copyStageSources by tasks.registering(Sync::class) {
  from(projectDir.parentFile.resolve("app/src/main/java/com/example/ui/screens/NativeStagePrototype.kt")) {
    into("com/example/ui/screens")
  }
  from(projectDir.parentFile.resolve("app/src/debug/java/com/example/ui/screens/NativeStagePreviewActivity.kt")) {
    into("com/example/ui/screens")
  }
  from(projectDir.parentFile.resolve("app/src/main/java/com/example/ui/theme")) {
    include("Theme.kt","Type.kt")
    into("com/example/ui/theme")
  }
  into(stageSources)
}
val copyStageResources by tasks.registering(Sync::class) {
  from(projectDir.parentFile.resolve("app/src/main/res/drawable/relaxia_logo.webp")) { into("drawable") }
  from(projectDir.parentFile.resolve("app/src/main/res/font")) {
    include("noto_arabic_regular.ttf","noto_arabic_medium.ttf","noto_arabic_semibold.ttf","noto_arabic_bold.ttf")
    into("font")
  }
  into(stageResources)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }
  defaultConfig {
    applicationId = "com.aistudio.layalilounge.x9m4kp.stagepreview2"
    minSdk = 24
    targetSdk = 36
    versionCode = 2
    versionName = "1.1-preview"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }
  // AGP 9 rejects Provider values in the legacy SourceSet API.
  // Concrete directories plus explicit preBuild dependencies keep generation ordered.
  // Built-in Kotlin only reads additional Kotlin roots from AndroidSourceSet.kotlin.
  sourceSets.getByName("main").kotlin.srcDir(stageSources.get().asFile)
  sourceSets.getByName("main").res.srcDir(stageResources.get().asFile)
  buildFeatures { compose = true }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
}
androidComponents {
  // Only a debug-signed side-by-side install; never a release candidate.
  beforeVariants(selector().withBuildType("release")) { it.enable = false }
}
tasks.named("preBuild") { dependsOn(copyStageSources,copyStageResources) }

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.core.ktx)
  testImplementation(libs.junit)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.robolectric)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
}

tasks.withType<Test>().configureEach {
  systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
}

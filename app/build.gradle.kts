import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.time.Duration

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

// Native transport POC is not compiled or packaged in normal builds.
val nativeLivePoc = providers.gradleProperty("RELAXIA_NATIVE_LIVE_POC").orElse("false").get() == "true"

android {
  if (nativeLivePoc) {
    sourceSets.getByName("debug").kotlin.srcDir("src/nativeLivePoc/java")
    sourceSets.getByName("testDebug").kotlin.srcDir("src/nativeLivePocTest/java")
  }
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    // QA preview uses a separate install identity; the production applicationId is untouched.
    applicationId = if (providers.gradleProperty("RELAXIA_QA_SIDE_BY_SIDE").orElse("false").get() == "true") "com.aistudio.layalilounge.x9m4kp.qa116" else "com.aistudio.layalilounge.x9m4kp"
    manifestPlaceholders["relaxiaAppLabel"] = if (providers.gradleProperty("RELAXIA_QA_SIDE_BY_SIDE").orElse("false").get() == "true") "Relaxia 11.7 QA" else "Relaxia"
    minSdk = 24
    targetSdk = 36
    val backendUrl = providers.gradleProperty("LAYALI_API_URL").orElse("").get()
    require(backendUrl.isBlank() || backendUrl.matches(Regex("https://[a-zA-Z0-9.-]+(?::[0-9]+)?"))) {
      "LAYALI_API_URL must be an HTTPS origin"
    }
    buildConfigField("String", "LAYALI_API_URL", "\"$backendUrl\"")
    // Both independent gates are OFF in review/default builds. Set true only
    // after the public TLS endpoints and their intended backend are verified.
    val apiDomainVerified = providers.gradleProperty("RELAXIA_API_DOMAIN_VERIFIED").orElse("false").get() == "true"
    val websiteVerified = providers.gradleProperty("RELAXIA_WEBSITE_VERIFIED").orElse("false").get() == "true"
    require(backendUrl != "https://api.relaxiaapp.com" || apiDomainVerified) {
      "Do not configure the branded API origin before its deployment is verified"
    }
    buildConfigField("boolean", "RELAXIA_API_DOMAIN_VERIFIED", apiDomainVerified.toString())
    buildConfigField("boolean", "RELAXIA_WEBSITE_VERIFIED", websiteVerified.toString())

    versionCode = 89
    versionName = "11.7.48"
    val revision = providers.environmentVariable("GITHUB_SHA").orElse("local").get().take(12)
    buildConfigField("String", "BUILD_REVISION", "\"$revision\"")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      val qaPreview = providers.gradleProperty("RELAXIA_QA_SIDE_BY_SIDE").orElse("false").get() == "true"
      val qaPassword = System.getenv("RELAXIA_NEXT_STORE_PASSWORD")
      if (qaPreview && !qaPassword.isNullOrBlank()) {
        // Stable signing key stays in protected Actions secrets, never in Git.
        storeFile = file("${rootDir}/relaxia-next.jks")
        storePassword = qaPassword
        keyAlias = "relaxia_next"
        keyPassword = qaPassword
      } else {
        storeFile = file("${rootDir}/debug.keystore")
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
      }
    }
  }

  buildTypes {
    release {
      isDebuggable = false
      manifestPlaceholders["relaxiaAppLabel"] = "Relaxia"
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      // Produce an UNINSTALLABLE unsigned production artifact for signature recovery.
      // A distributable update still requires the exact original private signing key.
      signingConfig = if (providers.gradleProperty("RELAXIA_UNSIGNED_BUILD").orElse("false").get() == "true") null else signingConfigs.getByName("release")
    }
    debug {
      buildConfigField("boolean", "RELAXIA_REWARDED_QA", providers.gradleProperty("RELAXIA_REWARDED_QA").orElse("false").get().equals("true", ignoreCase = true).toString())
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = if (providers.gradleProperty("RELAXIA_UNSIGNED_BUILD").orElse("false").get() == "true") null else signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    isCoreLibraryDesugaringEnabled = true
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation("com.inmobi:inmobicmp:2.4.3") // TCF 2.3; not an ad-serving SDK
  // InMobi CMP uses Android View dialogs; Compose Material3 does not provide Theme.Design.BottomSheetDialog.
  implementation("com.google.android.material:material:1.13.0")
  implementation("androidx.appcompat:appcompat:1.7.1")
  coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
  if (nativeLivePoc) {
    add("debugImplementation", "io.livekit:livekit-android:2.32.0")
  }
  debugImplementation("com.google.android.gms:play-services-ads:25.5.0")
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  implementation("com.google.firebase:firebase-messaging")
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  // Resilient vertically cropped reels playback with network/range handling.
  implementation("com.google.zxing:core:3.5.3")
  implementation("androidx.media3:media3-exoplayer:1.11.1")
  implementation("androidx.media3:media3-ui:1.11.1")
  implementation("androidx.media3:media3-exoplayer-ima:1.11.1")
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}

tasks.withType<Test> {
  systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
  failFast = true
  timeout.set(Duration.ofMinutes(2))
  testLogging {
    events("passed", "failed", "skipped")
  }
}

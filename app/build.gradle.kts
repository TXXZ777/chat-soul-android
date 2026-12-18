import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.chaquopy)
}

val localProps = Properties().apply {
  val f = rootProject.file("local.properties")
  if (f.exists()) {
    f.inputStream().use { load(it) }
  }
}

android {
  namespace = "com.chatsoul.her"
  compileSdk = 35
  defaultConfig {
    applicationId = "com.chatsoul.her"
    minSdk = 26
    targetSdk = 35
    versionCode = 1
    versionName = "1.0.3"
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    ndk {
      abiFilters += listOf("arm64-v8a", "x86_64")
    }
  }

  signingConfigs {
    val storePath = localProps.getProperty("RELEASE_STORE_FILE") ?: System.getenv("RELEASE_STORE_FILE")
    val storePwd = localProps.getProperty("RELEASE_STORE_PASSWORD") ?: System.getenv("RELEASE_STORE_PASSWORD")
    val keyAliasVal = localProps.getProperty("RELEASE_KEY_ALIAS") ?: System.getenv("RELEASE_KEY_ALIAS")
    val keyPwd = localProps.getProperty("RELEASE_KEY_PASSWORD") ?: System.getenv("RELEASE_KEY_PASSWORD")
    if (!storePath.isNullOrBlank() && !storePwd.isNullOrBlank() && !keyAliasVal.isNullOrBlank() && !keyPwd.isNullOrBlank()) {
      create("release") {
        storeFile = file(storePath)
        storePassword = storePwd
        keyAlias = keyAliasVal
        keyPassword = keyPwd
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      signingConfigs.findByName("release")?.let { signingConfig = it }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

chaquopy {
  defaultConfig {
    version = "3.12"
    val pyProp = (project.findProperty("chaquopy.buildPython") as String?)
      ?: localProps.getProperty("chaquopy.buildPython")
    if (!pyProp.isNullOrBlank()) {
      buildPython(pyProp)
    }
    pip {
      // Pinned to match ../chat-soul/requirements-lock.txt (Python 3.12).
      // Pillow stays at 11.0.0 because that is the newest prebuilt Chaquopy Android wheel.
      install("httpx==0.29.0")
      install("httpcore==1.0.9")
      install("anyio==4.16.0")
      install("h11==0.16.0")
      install("idna==3.22")
      install("typing-extensions==4.16.0")
      install("socksio==1.0.0")
      install("certifi==2026.11.20")
      install("websockets==17.4")
      install("Pillow==11.0.0")
      install("tzdata==2026.6")
    }
  }
  sourceSets {
    getByName("main") {
      srcDir("src/main/python")
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies (Zero GMS / Zero Firebase)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.service)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.kotlinx.coroutines.android)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation("org.json:json:20240303")

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}

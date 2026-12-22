plugins {
  // AGP 9 compiles Kotlin itself; there is no separate Kotlin Android plugin to apply.
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.ksp)
}

android {
  namespace = "com.axh.makemeat"
  compileSdk { version = release(37) { minorApiLevel = 2 } }

  defaultConfig {
    applicationId = "com.axh.makemeat"
    minSdk = 36
    targetSdk = 37
    versionCode = 2
    versionName = "1.0.1"
  }

  buildFeatures {
    compose = true
    buildConfig = true
  }

  // The release key lives outside the repo and must never be replaced, or updates will not install.
  // Without these properties (in ~/.gradle/gradle.properties) the release APK is unsigned.
  val keystorePath = providers.gradleProperty("makeMeatKeystore").orNull
  signingConfigs {
    if (keystorePath != null) {
      create("release") {
        storeFile = file(keystorePath)
        storePassword = providers.gradleProperty("makeMeatKeystorePassword").orNull
        keyAlias = providers.gradleProperty("makeMeatKeyAlias").getOrElse("makemeat")
        keyPassword = providers.gradleProperty("makeMeatKeyPassword").orNull
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      signingConfig = signingConfigs.findByName("release")
    }
    // The debug build can replay captures and simulated cooks, so it installs beside the real one.
    debug { applicationIdSuffix = ".debug" }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
  }

  sourceSets.getByName("debug").assets.directories.add(rootProject.file("tools/captures").path)
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
  implementation(project(":core"))
  implementation(platform(libs.compose.bom))
  implementation(libs.compose.material3)
  implementation(libs.compose.ui)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.process)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.room.runtime)
  ksp(libs.room.compiler)
}

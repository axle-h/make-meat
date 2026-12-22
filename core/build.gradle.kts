plugins {
  alias(libs.plugins.kotlin.jvm)
  alias(libs.plugins.kotlin.serialization)
}

kotlin {
  compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21 }
}

java {
  sourceCompatibility = JavaVersion.VERSION_21
  targetCompatibility = JavaVersion.VERSION_21
}

dependencies {
  api(libs.kotlinx.serialization.json)
  testImplementation(libs.junit)
}

tasks.test {
  maxParallelForks = 4
  testLogging { showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT }
  // The captures are shared with the Python tools rather than copied.
  inputs.dir(rootProject.file("tools/captures"))
  systemProperty("captures", rootProject.file("tools/captures").path)
  systemProperty("sources", rootDir.path)
}

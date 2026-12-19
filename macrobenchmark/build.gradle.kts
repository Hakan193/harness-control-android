// 0.9.5: measuring module (Macrobenchmark 1.5.0, Apache-2.0; the Baseline Profile plugin 1.5.0 is built against AGP 9.6.0 and "no longer needs newDsl=false in AGP 9.0",
// but it is NOT used: the profile is pulled by hand, so that the normal build is not touched). Only part of the build with -PhcMacro=true (settings.gradle.kts).
// Not built yet: the first run of `./gradlew :macrobenchmark:assembleBenchmark` is the proof that these lines are right.
plugins {
    id("com.android.test")
}

android {
    namespace = "io.harnesscontrol.macro"
    compileSdk = 37
    compileSdkMinor = 1
    buildToolsVersion = "36.1.0"
    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    targetProjectPath = ":app"
    buildTypes {
        create("benchmark") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
    implementation("androidx.test.ext:junit:1.3.0") // Apache-2.0, test only
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0") // Apache-2.0, test only
}

androidComponents {
    beforeVariants(selector().all()) { it.enable = it.buildType == "benchmark" }
}

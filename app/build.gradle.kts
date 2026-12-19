import java.util.Properties
import java.util.UUID

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing: from the environment (HC_KEYSTORE, HC_KEYSTORE_PASSWORD, HC_KEY_ALIAS, HC_KEY_PASSWORD) or from a keystore.properties in the
// project root (storeFile, storePassword, keyAlias, keyPassword). Both stay out of git. Without either, assembleRelease gives an unsigned APK.
val signing: Map<String, String> = run {
    val f = rootProject.file("keystore.properties")
    val p = Properties().also { if (f.isFile) f.inputStream().use(it::load) }
    fun pick(env: String, key: String) = System.getenv(env)?.takeIf { it.isNotEmpty() } ?: p.getProperty(key)
    listOfNotNull(
        pick("HC_KEYSTORE", "storeFile")?.let { "storeFile" to it },
        pick("HC_KEYSTORE_PASSWORD", "storePassword")?.let { "storePassword" to it },
        pick("HC_KEY_ALIAS", "keyAlias")?.let { "keyAlias" to it },
        pick("HC_KEY_PASSWORD", "keyPassword")?.let { "keyPassword" to it },
    ).toMap()
}

android {
    namespace = "io.harnesscontrol.app"
    compileSdk = 37
    compileSdkMinor = 1
    buildToolsVersion = "36.1.0"

    defaultConfig {
        applicationId = "io.harnesscontrol.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 25
        versionName = "0.9.5"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") } // 0.9.4: no lib/armeabi, lib/mips, lib/mips64 (the old ABIs that JNA brings along) in the APK
    }

    buildFeatures { compose = true }

    testOptions { unitTests.isIncludeAndroidResources = true } // Robolectric: the chat field is tested as a composable on the JVM

    signingConfigs {
        if (signing.size == 4) create("release") {
            storeFile = rootProject.file(signing.getValue("storeFile")).takeIf { it.isFile } ?: file(signing.getValue("storeFile"))
            storePassword = signing.getValue("storePassword")
            keyAlias = signing.getValue("keyAlias")
            keyPassword = signing.getValue("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        // 0.9.5: the variant the macrobenchmark module measures: the release code (R8 on), signed with the debug key, profileable from the shell (src/benchmark/AndroidManifest.xml). Never shipped.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended") // Material Icons (Rounded family), Apache-2.0: the one icon family of the app
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.biometric:biometric:1.4.0")
    implementation("androidx.fragment:fragment-ktx:1.9.1")
    implementation("org.connectbot.sshlib:sshlib:0.6.13")
    implementation("org.connectbot:termlib:0.4.0")
    implementation("com.google.zxing:core:3.5.3") // QR codes: made and read here, Apache-2.0, pure Java
    implementation("androidx.camera:camera-camera2:1.4.2") // live QR scan; Apache-2.0
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("io.ktor:ktor-io-jvm:3.6.2") // byte channels of the SSH library's stream forwarding (already in the app through sshlib; named here to use it directly)
    implementation("org.conscrypt:conscrypt-android:2.10.0") // Ed25519 signatures: the platform provider rejects sshlib's own Ed25519 key class
    implementation("org.bouncycastle:bcprov-jdk18on:1.80.2") // Argon2id for the backup password (lightweight API only, no provider); Bouncy Castle Licence = MIT style
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.unifiedpush.android:connector:3.3.6") // push through a UnifiedPush app of the phone (ntfy, ...), Apache-2.0, no Google service
    implementation("com.alphacephei:vosk-android:0.3.75") // offline wake word; Apache-2.0 (pom). 0.3.47 shipped libvosk.so with 4 KB alignment (16 KB devices: Android warning); from 0.3.70 arm64 and x86_64 are 16 KB. Its pom leaves out JNA, so JNA is named next:
    implementation("net.java.dev.jna:jna:5.18.1@aar") // 5.13.0 had libjnidispatch.so x86_64 with 4 KB alignment, 5.18.1 all ABIs 16 KB. JNA: Apache-2.0 or LGPL-2.1 (dual-licensed); used here under Apache-2.0
    runtimeOnly("org.slf4j:slf4j-nop:2.0.20") // sshlib logs through slf4j; with no backend nothing is written

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // the Android stubs of org.json do nothing on the JVM
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("org.robolectric:robolectric:4.14.1") // test only (not in the APK): Compose UI test of the chat field on the JVM
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest") // the ComponentActivity the Compose rule starts; debug build only
}

tasks.withType<Test>().configureEach {
    dependsOn("sbom") // SbomTest reads the file the task writes
    // JVM test against a throwaway server: connection data comes from the environment, never from files in the repo.
    listOf("HC_TEST_HOST", "HC_TEST_PORT", "HC_TEST_USER", "HC_TEST_PW", "HC_TEST_KEYDIR", "HC_TEST_KANAL_TOKEN", "HC_TEST_GUEST_TOKEN").forEach { k ->
        System.getenv(k)?.let { environment(k, it) }
    }
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = false }
}

// SBOM: ./gradlew sbom writes build/sbom/harness-control-sbom.cdx.json (CycloneDX 1.5): every library that ends up in the release APK (releaseRuntimeClasspath) with group, name, version, package URL and
// who needs whom. No plugin, no network (the resolution is the one the build already did). No time stamp, so the same libraries give the same file (reproducible builds). Licences are not in it:
// the pom of a library is not read here, see NOTICE for them. Publish the file next to the .sha256 of the APK.
tasks.register("sbom") {
    group = "verification"
    description = "Writes the CycloneDX SBOM of the libraries inside the release APK to build/sbom/harness-control-sbom.cdx.json"
    val out = layout.buildDirectory.file("sbom/harness-control-sbom.cdx.json")
    val appVersion = android.defaultConfig.versionName
    val appId = android.defaultConfig.applicationId
    outputs.upToDateWhen { false }
    doLast {
        val root = configurations.getByName("releaseRuntimeClasspath").incoming.resolutionResult.root
        val found = linkedMapOf<String, org.gradle.api.artifacts.result.ResolvedComponentResult>()
        fun ref(c: org.gradle.api.artifacts.result.ResolvedComponentResult) = "${c.moduleVersion!!.group}:${c.moduleVersion!!.name}:${c.moduleVersion!!.version}"
        fun walk(c: org.gradle.api.artifacts.result.ResolvedComponentResult) {
            for (d in c.dependencies) {
                val t = (d as? org.gradle.api.artifacts.result.ResolvedDependencyResult)?.selected ?: continue
                if (t.id is org.gradle.api.artifacts.component.ModuleComponentIdentifier && found.putIfAbsent(ref(t), t) == null) walk(t)
            }
        }
        walk(root)
        val sorted = found.toSortedMap()
        fun refsOf(c: org.gradle.api.artifacts.result.ResolvedComponentResult) = c.dependencies.mapNotNull { (it as? org.gradle.api.artifacts.result.ResolvedDependencyResult)?.selected }.map { ref(it) }.filter { it in sorted }.distinct().sorted()
        val bom = linkedMapOf<String, Any>(
            "bomFormat" to "CycloneDX",
            "specVersion" to "1.5",
            "serialNumber" to "urn:uuid:" + UUID.nameUUIDFromBytes(sorted.keys.joinToString("\n").toByteArray()),
            "version" to 1,
            "metadata" to mapOf("component" to mapOf("type" to "application", "bom-ref" to appId, "name" to appId, "version" to appVersion, "licenses" to listOf(mapOf("license" to mapOf("id" to "Apache-2.0"))))),
            "components" to sorted.map { (r, c) ->
                val m = c.moduleVersion!!
                mapOf("type" to "library", "bom-ref" to r, "group" to m.group, "name" to m.name, "version" to m.version, "purl" to "pkg:maven/${m.group}/${m.name}@${m.version}")
            },
            "dependencies" to (listOf(mapOf("ref" to appId, "dependsOn" to refsOf(root))) + sorted.map { (r, c) -> mapOf("ref" to r, "dependsOn" to refsOf(c)) }),
        )
        out.get().asFile.apply { parentFile.mkdirs() }.writeText(groovy.json.JsonOutput.prettyPrint(groovy.json.JsonOutput.toJson(bom)) + "\n")
    }
}

import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.google.devtools.ksp)
    alias(libs.plugins.dagger.hilt.android)
}

val localProperties = Properties().apply {
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        localPropertiesFile.inputStream().use { load(it) }
    }
}

fun signingValue(key: String): String? =
    localProperties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
        ?: providers.environmentVariable(key).orNull?.trim()?.takeIf { it.isNotEmpty() }

android {
    namespace = "io.github.ksvxydv.bunkmath"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.ksvxydv.bunkmath"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "1.3.0"

        buildConfigField(
            "String",
            "TIMETABLE_SCANNER_URL",
            "\"https://bunkmath-scanner.ksvcodes.workers.dev\"",
        )

        val appClientToken = providers.gradleProperty("bunkmath.appToken").orNull?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: providers.environmentVariable("BUNKMATH_APP_TOKEN").orNull?.trim()
            ?: ""
        val escapedAppClientToken = appClientToken
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
        buildConfigField(
            "String",
            "APP_CLIENT_TOKEN",
            "\"$escapedAppClientToken\"",
        )

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testBuildType = providers.gradleProperty("bunkmath.testBuildType").orNull ?: "debug"

    signingConfigs {
        create("release") {
            val keystorePath = signingValue("BUNKMATH_KEYSTORE_PATH")
            val storePasswordValue = signingValue("BUNKMATH_KEYSTORE_PASSWORD")
            val keyAliasValue = signingValue("BUNKMATH_KEY_ALIAS")
            val keyPasswordValue = signingValue("BUNKMATH_KEY_PASSWORD")

            if (keystorePath != null &&
                storePasswordValue != null &&
                keyAliasValue != null &&
                keyPasswordValue != null
            ) {
                storeFile = rootProject.file(keystorePath)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (providers.gradleProperty("bunkmath.testBuildType").orNull == "release") {
                proguardFile("release-test-compat-rules.pro")
            }
            testProguardFile("test-proguard-rules.pro")
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile?.exists() == true) {
                signingConfig = releaseSigning
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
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
            excludes += "org/bouncycastle/pqc/**"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

androidComponents {
    beforeVariants(selector().withBuildType("release")) { variantBuilder ->
        (variantBuilder as? com.android.build.api.variant.HasHostTestsBuilder)
            ?.hostTests
            ?.get(com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE)
            ?.enable = true
    }
}

kotlin {
    jvmToolchain(21)
}

val verifyReleaseManifestNoDatatransport by tasks.registering {
    group = "verification"
    description = "Fails if ML Kit Google Data Transport (CCT) components reappear in the merged release manifest."
    dependsOn("processReleaseMainManifest")
    val mergedManifest = layout.buildDirectory.file(
        "intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml",
    )
    inputs.file(mergedManifest)
    doLast {
        val manifestFile = mergedManifest.get().asFile
        if (!manifestFile.exists()) {
            throw GradleException("Merged release manifest not found: ${manifestFile.absolutePath}")
        }
        val document = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder().parse(manifestFile)
        val androidNs = "http://schemas.android.com/apk/res/android"
        val forbidden = setOf(
            "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery",
            "com.google.android.datatransport.runtime.scheduling.jobscheduling.JobInfoSchedulerService",
            "com.google.android.datatransport.runtime.scheduling.jobscheduling.AlarmManagerSchedulerBroadcastReceiver",
        )
        val found = sortedSetOf<String>()
        for (tag in listOf("service", "receiver")) {
            val nodes = document.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val elem = nodes.item(i) as? org.w3c.dom.Element ?: continue
                val name = elem.getAttributeNS(androidNs, "name")
                if (name in forbidden) found.add(name)
            }
        }
        if (found.isNotEmpty()) {
            throw GradleException(
                "Forbidden datatransport CCT components found in merged release manifest:\n" +
                    found.joinToString("\n") { " - $it" },
            )
        }
    }
}

tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" }.configureEach {
    dependsOn(verifyReleaseManifestNoDatatransport)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":shared"))

    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    // Core Android & Lifecycle
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    // Compose Material 3 & Icons
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Navigation Compose
    implementation(libs.androidx.navigation.compose)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // DataStore, Serialization, Networking, On-Device PDF & Thin Play Services ML Kit
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.pdfbox.android)
    implementation(libs.play.services.mlkit.document.scanner)
    implementation(libs.play.services.mlkit.text.recognition)

    // Background Work & Glance Widget
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    // Charts (Vico M3)
    implementation(libs.vico.compose.m3)

    // Unit & Instrumented Tests
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
}

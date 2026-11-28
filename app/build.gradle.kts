import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

fun prop(name: String, fallback: String): String =
    (findProperty(name) as String?)?.takeIf { it.isNotBlank() } ?: fallback

val appVersionCode: Int = prop("subrunner.versionCode", "1").toInt()
val appVersionName: String = prop("subrunner.versionName", "1.0.0")
val compileSdkValue: Int = prop("subrunner.compileSdk", "37").toInt()
val targetSdkValue: Int = prop("subrunner.targetSdk", "36").toInt()

// Release signing is supplied by the environment (never committed).
val keystorePath: String? = System.getenv("SUBRUNNER_KEYSTORE_PATH")
val keystorePassword: String? = System.getenv("SUBRUNNER_KEYSTORE_PASSWORD")
val keyAliasValue: String? = System.getenv("SUBRUNNER_KEY_ALIAS")
val keyPasswordValue: String? = System.getenv("SUBRUNNER_KEY_PASSWORD")
val hasReleaseKey = !keystorePath.isNullOrBlank() && File(keystorePath).isFile()

android {
    namespace = "ir.subrunner"
    compileSdk = compileSdkValue
    compileSdkMinor = prop("subrunner.compileSdkMinor", "1").toInt()
    // No C/C++ sources live in the app module; the native engine arrives prebuilt as an AAR.

    defaultConfig {
        applicationId = "ir.subrunner.app"
        minSdk = 26
        targetSdk = targetSdkValue
        versionCode = appVersionCode
        versionName = appVersionName
        resourceConfigurations += listOf("en", "fa")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        base.archivesName.set("SubRunner-$appVersionName")
        buildConfigField("String", "SING_BOX_VERSION", "\"${prop("subrunner.singBoxVersion", "v1.14.6")}\"")
        buildConfigField("String", "SING_BOX_COMMIT", "\"${prop("subrunner.singBoxCommit", "a713aee3058f97f3facc98e85244a3e73c82dca1")}\"")
        buildConfigField("String", "BUILD_CHANNEL", "\"${prop("subrunner.channel", "dev")}\"")
    }

    signingConfigs {
        create("release") {
            if (hasReleaseKey) {
                storeFile = File(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue ?: keystorePassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
            isShrinkResources = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseKey) {
                signingConfigs.getByName("release")
            } else {
                // No owner keystore configured yet: the release variant is signed with the
                // debug identity and is explicitly reported as a TEST build by CI.
                signingConfigs.getByName("debug")
            }
            vcsInfo.include = false
        }
    }

    splits {
        abi {
            isEnable = true
            isUniversalApk = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.addAll("-Xjvm-default=all")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = false
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.kotlin_module",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
            )
        }
    }

    lint {
        abortOnError = true
        fatal += setOf("NewApi")
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    dependenciesInfo {
        includeInApk = false
    }

    applicationVariants.configureEach {
        outputs.configureEach {
            val output = this as com.android.build.gradle.internal.api.BaseVariantOutputImpl
            val abi = output.getFilter(com.android.build.OutputFile.ABI)
            val suffix = if (abi.isNullOrEmpty()) "universal" else abi
            val signer = when {
                buildType.name == "debug" -> "debug"
                hasReleaseKey -> "release"
                else -> "release-TESTKEY"
            }
            output.outputFileName = "SubRunner-$appVersionName-$suffix-$signer.apk"
        }
    }
}

dependencies {
    implementation(files("libs/libbox.aar"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.zxing.core)
    implementation(libs.snakeyaml)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)

    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.espresso.core)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    arg("room.generateKotlin", "true")
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

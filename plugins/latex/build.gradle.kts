import java.util.Properties

plugins {
    id("com.android.application")
}

android {
    namespace = "com.techflyers.prism.plugin.latex"
    ndkVersion = "28.2.13676358"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.techflyers.prism.plugin.latex"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.16.9-1"
        buildConfigField("String", "ENGINE_VERSION", "\"0.16.9\"")

        val abisProp = providers.gradleProperty("abis").orNull
        val buildAllAbis = abisProp == "all" || (abisProp == null && System.getenv("CI") == "true")
        val abis = when {
            buildAllAbis -> listOf("armeabi-v7a", "arm64-v8a", "x86_64")
            abisProp != null -> abisProp.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            else -> listOf("arm64-v8a")
        }
        ndk {
            abiFilters += abis
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            val localProperties = Properties()
            val localPropertiesFile = rootProject.file("local.properties")
            if (localPropertiesFile.exists()) {
                localPropertiesFile.inputStream().use { localProperties.load(it) }
            }
            val storeFilePath = localProperties.getProperty("signing.storeFilePath")
            if (!storeFilePath.isNullOrEmpty() && file(storeFilePath).exists()) {
                storeFile = file(storeFilePath)
                storePassword = localProperties.getProperty("signing.storePassword")
                keyAlias = localProperties.getProperty("signing.keyAlias")
                keyPassword = localProperties.getProperty("signing.keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val releaseSigning = signingConfigs.getByName("release")
            signingConfig = if (releaseSigning.storeFile != null) {
                releaseSigning
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    flavorDimensions += "distribution"
    val githubHostCerts = providers.gradleProperty("prism.hostCerts.github").orNull.orEmpty()
    val playHostCerts = providers.gradleProperty("prism.hostCerts.play").orNull.orEmpty()
    val fdroidHostCerts = providers.gradleProperty("prism.hostCerts.fdroid").orNull.orEmpty()
    productFlavors {
        create("github") {
            dimension = "distribution"
            isDefault = true
            buildConfigField("String", "DISTRIBUTION_FLAVOR", "\"github\"")
            buildConfigField("String", "HOST_TRUSTED_CERTS", "\"$githubHostCerts\"")
        }
        create("play") {
            dimension = "distribution"
            applicationIdSuffix = ".play"
            buildConfigField("String", "DISTRIBUTION_FLAVOR", "\"play\"")
            buildConfigField("String", "HOST_TRUSTED_CERTS", "\"$playHostCerts\"")
        }
        create("fdroid") {
            dimension = "distribution"
            applicationIdSuffix = ".fdroid"
            buildConfigField("String", "DISTRIBUTION_FLAVOR", "\"fdroid\"")
            buildConfigField("String", "HOST_TRUSTED_CERTS", "\"$fdroidHostCerts\"")
        }
    }

    // Optional path to NDK-built libtectonic.so (<dir>/<abi>/libtectonic.so).
    // Never commit prebuilt binaries into git; CI or F-Droid runs build-native.sh.
    val nativeDir = providers.gradleProperty("prism.latexNativeDir").orNull
    if (!nativeDir.isNullOrBlank()) {
        val dirFile = file(nativeDir)
        val requestedAbis = android.defaultConfig.ndk.abiFilters
        val missingAbis = requestedAbis.filter { abi -> !dirFile.resolve("$abi/libtectonic.so").isFile }
        if (missingAbis.isNotEmpty()) {
            throw GradleException(
                "prism.latexNativeDir is set to '$nativeDir', but missing libtectonic.so for ABI(s): " +
                    missingAbis.joinToString(", ") +
                    ". Run plugins/latex/build-native.sh or pass matching -Pabis=..."
            )
        }
        sourceSets.getByName("main").jniLibs.directories.add(nativeDir)
    }

    packaging {
        jniLibs.useLegacyPackaging = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    val usePublishedPluginApi = providers.gradleProperty("usePublishedPluginApi").orNull?.toBoolean() == true
    val pluginApiVersion = providers.gradleProperty("pluginApiVersion").orNull ?: "0.1.0"
    if (usePublishedPluginApi) {
        implementation("com.techflyers.prism:plugin-api:$pluginApiVersion")
    } else {
        implementation(project(":plugin-api"))
    }
    implementation(libs.androidx.core.ktx)
}

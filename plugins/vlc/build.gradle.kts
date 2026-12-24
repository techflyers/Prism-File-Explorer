import java.util.Properties

plugins {
    id("com.android.application")
}

android {
    namespace = "com.techflyers.prism.plugin.vlc"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.techflyers.prism.plugin.vlc"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "3.7.8-1"
        buildConfigField("String", "ENGINE_VERSION", "\"3.7.8\"")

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

    packaging {
        jniLibs.excludes += setOf("**/x86/*.so")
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
    val vlcLibAar = providers.gradleProperty("prism.vlcLibAar").orNull
    if (!vlcLibAar.isNullOrBlank()) {
        val aarFile = file(vlcLibAar)
        if (!aarFile.isFile) {
            throw GradleException(
                "prism.vlcLibAar is set to '$vlcLibAar', but that file does not exist. " +
                    "Run plugins/vlc/build-native.sh or unset prism.vlcLibAar."
            )
        }
        implementation(files(aarFile))
        implementation("androidx.annotation:annotation:1.7.1")
        implementation(kotlin("stdlib"))
    } else {
        implementation(libs.libvlc.all)
    }
}

import com.android.build.api.variant.FilterConfiguration
import java.util.Properties

plugins {
    id("com.android.application")
}

val abisProp = providers.gradleProperty("abis").orNull
val requestedAbis = when {
    abisProp == "all" -> listOf("armeabi-v7a", "arm64-v8a", "x86_64")
    !abisProp.isNullOrBlank() -> abisProp.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    else -> listOf("arm64-v8a")
}
val forceAbiSplits = providers.gradleProperty("prism.officeAbiSplits").orNull?.toBoolean() == true
val enableAbiSplits = requestedAbis.size > 1 || forceAbiSplits
val abiVersionCodes = mapOf(
    "armeabi-v7a" to 1,
    "arm64-v8a" to 2,
    "x86_64" to 3
)

android {
    namespace = "com.techflyers.prism.plugin.office"
    ndkVersion = "28.2.13676358"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.techflyers.prism.plugin.office"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "2.0-1"
        buildConfigField("String", "ENGINE_VERSION", "\"lo-lite-2.0\"")

        if (!enableAbiSplits) {
            ndk {
                abiFilters += requestedAbis
            }
        }
    }

    splits {
        abi {
            isEnable = enableAbiSplits
            reset()
            if (enableAbiSplits) {
                include(*requestedAbis.toTypedArray())
                isUniversalApk = false
            }
        }
    }

    packaging {
        jniLibs.useLegacyPackaging = true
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

    // Optional path to LibreOfficeKit native runtime (<dir>/<abi>/liblo-native-code.so + <dir>/assets/...).
    val officeNativeDir = providers.gradleProperty("prism.officeNativeDir").orNull
    if (!officeNativeDir.isNullOrBlank()) {
        val dirFile = file(officeNativeDir)
        val missingAbis = requestedAbis.filter { abi ->
            !dirFile.resolve("$abi/liblo-native-code.so").isFile
        }
        val hasFundamentalRc = dirFile.resolve("assets/program/fundamentalrc").isFile
        if (missingAbis.isNotEmpty() || !hasFundamentalRc) {
            throw GradleException(
                "prism.officeNativeDir='$officeNativeDir' incomplete " +
                    "(missing ABI(s): ${missingAbis.joinToString(", ").ifEmpty { "none" }}; " +
                    "assets/program/fundamentalrc present: $hasFundamentalRc). " +
                    "Run plugins/office/build-native.sh or pass matching -Pabis=..."
            )
        }
        sourceSets.getByName("main").jniLibs.directories.add(officeNativeDir)
        sourceSets.getByName("main").assets.directories.add(dirFile.resolve("assets").absolutePath)
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    onVariants { variant ->
        if (enableAbiSplits) {
            variant.outputs.forEach { output ->
                val abiFilter = output.filters.find {
                    it.filterType == FilterConfiguration.FilterType.ABI
                }?.identifier
                val abiCode = abiFilter?.let { abiVersionCodes[it] }
                if (abiCode != null) {
                    val baseCode = output.versionCode.orNull ?: 1
                    output.versionCode.set(baseCode * 10 + abiCode)
                }
            }
        }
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

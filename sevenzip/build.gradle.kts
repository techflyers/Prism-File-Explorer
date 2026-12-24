plugins {
    id("com.android.library")
}

android {
    namespace = "com.techflyers.sevenzip"
    ndkVersion = "28.2.13676358"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        minSdk = 26
        externalNativeBuild {
            cmake {
                arguments(
                    "-DANDROID_STL=c++_static"
                )
            }
        }
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64")
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            externalNativeBuild {
                cmake {
                    arguments("-DPRISM_DISABLE_RAR=OFF")
                }
            }
        }
        create("play") {
            dimension = "distribution"
            externalNativeBuild {
                cmake {
                    arguments("-DPRISM_DISABLE_RAR=OFF")
                }
            }
        }
        create("fdroid") {
            dimension = "distribution"
            externalNativeBuild {
                cmake {
                    arguments("-DPRISM_DISABLE_RAR=ON")
                }
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    externalNativeBuild {
        cmake {
            path("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

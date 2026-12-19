import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.InstrumentationScope
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "com.techflyers.compose.file.explorer"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.techflyers.compose.file.explorer"
        minSdk = 26
        targetSdk = 36
        versionCode = 19
        versionName = "2.7"
        externalNativeBuild {
            cmake {
                cFlags("-O2")
            }
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        viewBinding = true
    }

    androidResources {
        generateLocaleConfig = true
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
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val releaseSigning = signingConfigs.getByName("release")
            signingConfig = if (releaseSigning.storeFile != null) {
                releaseSigning
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    packaging {
        resources {
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            excludes += setOf("META-INF/LICENSE.md", "META-INF/NOTICE.md") // duplicated across BouncyCastle jars
            // APKEditor.jar bundles framework stubs for API 22-35. Its merger only needs the newest, and its
            // scan reaches android-35 only if android-34 is present, so keep those two and drop the rest.
            excludes += (22..33).map { "frameworks/android/android-$it.apk" }
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true

        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    baselineProfile {
        dexLayoutOptimization = true
    }

    packaging {
        jniLibs.useLegacyPackaging = true
        // Keep 32-bit x86 out, and exclude on-demand LibVLC & Filament .so libraries so they
        // add zero APK size until downloaded into noBackupFilesDir at runtime.
        jniLibs.excludes += setOf(
            "**/x86/*.so",
            "**/libvlc.so",
            "**/libvlcjni.so",
            "**/libc++_shared.so",
            "**/libfilament-jni.so",
            "**/libgltfio-jni.so",
            "**/libfilament-utils-jni.so"
        )
    }

    splits {
        abi {
            isEnable = true
            reset()
            // Local builds default to arm64-v8a only; CI or -Pabis=all builds every ABI + universal APK.
            val abisProp = providers.gradleProperty("abis").orNull
            val buildAllAbis = abisProp == "all" || (abisProp == null && System.getenv("CI") == "true")
            val abis = when {
                // No 32-bit x86: lib7za.so (and on-demand libtectonic.so) have no x86 build
                buildAllAbis -> listOf("armeabi-v7a", "arm64-v8a", "x86_64")
                abisProp != null -> abisProp.split(",")
                else -> listOf("arm64-v8a")
            }
            include(*abis.toTypedArray())
            isUniversalApk = buildAllAbis
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    "baselineProfile"(project(":baselineprofile"))
    implementation(libs.androidx.profileinstaller)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    // Terminal Emulator
    implementation(project(":terminal-emulator"))
    implementation(project(":terminal-view"))
    implementation(project(":proot"))
    implementation(project(":link2symlink"))
    implementation(project(":usb-fs"))

    // Local/File-based dependencies
    implementation(files("libs/APKEditor.jar"))
    implementation(files("libs/mupdf-fitz-slim.aar"))

    // AndroidX - Core & Lifecycle
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose.android)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.material)

    // Jetpack Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.icons.extended)
    implementation(libs.androidx.compose.material3)

    // Other Jetpack & Android Libraries
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.muxer)
    implementation(libs.androidx.palette.ktx)

    // On-demand LibVLC Java bindings (native .so downloaded at runtime)
    implementation(libs.libvlc.all) {
        exclude(group = "androidx.legacy", module = "legacy-support-v4")
    }

    // On-demand Google Filament 3D rendering Java bindings (native .so downloaded at runtime)
    implementation(libs.filament.android)
    implementation(libs.filament.gltfio)
    implementation(libs.filament.utils)

    // Sora Code Editor
    implementation(libs.sora.editor)
    implementation(libs.sora.editor.language.java)
    implementation(libs.sora.editor.language.textmate)

    // Image Loading - Coil
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.coil.svg)
    implementation(libs.coil.video)
    implementation(libs.jxl.coder.coil)
    implementation(libs.avif.coder.coil)
    implementation(libs.zoomable.image.coil3)
    implementation(libs.okio)

    // Third-Party UI/Compose Utilities
    implementation(libs.cascade.compose)
    implementation(libs.compose.swipebox)
    implementation(libs.reorderable)

    // Third-Party General Utilities
    implementation(libs.apksig)
    implementation(libs.commons.net)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.storage)
    implementation(libs.zip4j)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.rtfparserkit)

    // Networking (Convertio API)
    implementation(libs.okhttp)

    // ONNX Runtime (FileAI Semantic Search)
    implementation(libs.onnxruntime.android)

    // Jetpack PDF viewer — native text selection + native Find-in-document
    implementation("androidx.pdf:pdf-viewer-fragment:1.0.0-beta01")
    implementation("androidx.fragment:fragment-compose:1.9.1")

    implementation(libs.commonmark)
    implementation(libs.commonmark.ext.gfm.tables)
    implementation(libs.commonmark.ext.gfm.strikethrough)
    implementation(libs.commonmark.ext.task.list.items)
    implementation(libs.commonmark.ext.autolink)
    implementation(libs.commonmark.ext.footnotes)
    implementation(libs.commonmark.ext.heading.anchor)
    implementation(libs.commonmark.ext.yaml.front.matter)

    implementation(libs.sshj)
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.87")

    // SMB2/3 client; smbj-rpc (dcerpc) lists shares. Its -jre Guava is excluded so the
    // -android Guava that Media3 already brings is used instead.
    implementation(libs.smbj) {
        exclude(group = "org.bouncycastle", module = "bcprov-jdk18on")
    }
    implementation(libs.smbj.rpc) {
        exclude(group = "org.bouncycastle", module = "bcprov-jdk18on")
        exclude(group = "com.google.guava", module = "guava")
    }

    // QR Code Generation (offline)
    implementation("com.google.zxing:core:3.5.4")

    // Google ML Kit — on-device OCR for images and scanned PDFs
    implementation(libs.mlkit.text.recognition)

    // Shizuku (privileged file access)
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    testImplementation("junit:junit:4.13.2")
}

configurations.all {
    exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
    exclude(group = "org.bouncycastle", module = "bcpkix-jdk15to18")
    exclude(group = "org.bouncycastle", module = "bcutil-jdk15to18")
    // APKEditor.jar bundles javax.annotation.Nonnull/Nullable; exclude jsr305 brought transitively (e.g. media3-effect -> kotlinx-coroutines-guava -> guava)
    exclude(group = "com.google.code.findbugs", module = "jsr305")
}

abstract class NativeLoadRedirectVisitorFactory :
    AsmClassVisitorFactory<InstrumentationParameters.None> {

    override fun createClassVisitor(
        classContext: ClassContext,
        nextClassVisitor: ClassVisitor
    ): ClassVisitor {
        return object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
            override fun visitMethod(
                access: Int,
                name: String?,
                descriptor: String?,
                signature: String?,
                exceptions: Array<out String>?
            ): MethodVisitor {
                val mv = super.visitMethod(access, name, descriptor, signature, exceptions)
                return object : MethodVisitor(Opcodes.ASM9, mv) {
                    override fun visitMethodInsn(
                        opcode: Int,
                        owner: String?,
                        name: String?,
                        descriptor: String?,
                        isInterface: Boolean
                    ) {
                        if (opcode == Opcodes.INVOKESTATIC &&
                            owner == "java/lang/System" &&
                            name == "loadLibrary" &&
                            descriptor == "(Ljava/lang/String;)V"
                        ) {
                            super.visitMethodInsn(
                                Opcodes.INVOKESTATIC,
                                "com/techflyers/compose/file/explorer/engine/DynamicNativeLoader",
                                "loadLibrary",
                                "(Ljava/lang/String;)V",
                                false
                            )
                        } else {
                            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                        }
                    }
                }
            }
        }
    }

    override fun isInstrumentable(classData: ClassData): Boolean {
        val name = classData.className
        return name.startsWith("org.videolan.libvlc.") ||
            name.startsWith("com.google.android.filament.")
    }
}

androidComponents {
    onVariants { variant ->
        variant.instrumentation.transformClassesWith(
            NativeLoadRedirectVisitorFactory::class.java,
            InstrumentationScope.ALL
        ) {}
        variant.instrumentation.setAsmFramesComputationMode(
            FramesComputationMode.COPY_FRAMES
        )
    }
}
# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

-keep class ai.onnxruntime.** { *; }
-keep class org.libreoffice.kit.** { *; }
-keep class org.apache.harmony.** { *; }
-dontwarn org.apache.commons.compress.**
-dontwarn com.github.luben.zstd.**

# AWT classes referenced by desktop-oriented libraries
-dontwarn java.awt.**

# DocxWebRenderer print callbacks and JS interface
-keep class android.print.OpenLayoutResultCallback { *; }
-keep class android.print.OpenWriteResultCallback { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# WorkManager Room DB
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class com.techflyers.compose.file.explorer.** { *; }
-keep class org.eclipse.tm4e.** { *; }
-keep class org.joni.** { *; }
-keep class android.content.** { *; }
-keep class com.android.apksig.** { *; }

-keepnames interface * { *; }

# Suppress warnings from missing classes in SSHJ/EdDSA
-dontwarn sun.security.x509.X509Key

# BouncyCastle Cryptographic Provider (required for SSHJ KeyPairGenerator and Ciphers)
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

# SSHJ & Crypto Dependencies
-keep class net.schmizz.sshj.** { *; }
-dontwarn net.schmizz.sshj.**
-keep class com.hierynomus.** { *; }
-dontwarn com.hierynomus.**
-keep class net.i2p.crypto.eddsa.** { *; }
-dontwarn net.i2p.crypto.eddsa.**
-keep class com.jcraft.jzlib.** { *; }
-dontwarn com.jcraft.jzlib.**
-dontwarn org.slf4j.**
-dontwarn javax.security.auth.kerberos.**

# smbj (com.hierynomus.** is kept above). Its MBassador event bus finds @Handler methods by reflection.
-keep class net.engio.mbassy.** { *; }
-dontwarn net.engio.mbassy.**
# smbj-rpc (share listing)
-keep class com.rapid7.client.dcerpc.** { *; }
-dontwarn com.rapid7.client.dcerpc.**
-keep class com.rapid7.helper.** { *; }
-dontwarn com.rapid7.helper.**
-dontwarn javax.annotation.**
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Media3 Decoders
-keep class androidx.media3.decoder.** { *; }

# MuPDF Fitz JNI bindings
-keep class com.artifex.mupdf.fitz.** { *; }


# Dynamic on-demand native engines (LibVLC, Google Filament, ImageMagick MagickWand, Tectonic)
-keep class com.techflyers.compose.file.explorer.engine.** { *; }
-keep class com.techflyers.compose.file.explorer.screen.viewer.image.magick.** { *; }
-keep class com.techflyers.compose.file.explorer.screen.viewer.latex.engine.** { *; }
-keep class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.libvlc.**
-keep class com.google.android.filament.** { *; }
-dontwarn com.google.android.filament.**

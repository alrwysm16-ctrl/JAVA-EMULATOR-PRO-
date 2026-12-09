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

-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Keep J2ME ART Engine, DEX pipeline, M3G, MascotCapsule & Runtime Host
-keep class com.example.j2me.** { *; }
-keepclassmembers class com.example.j2me.** { *; }

# Keep Public Java J2ME & Vendor API packages exposed to DexClassLoader
-keep class javax.microedition.** { *; }
-keepclassmembers class javax.microedition.** { *; }
-keep class javax.bluetooth.** { *; }
-keepclassmembers class javax.bluetooth.** { *; }
-keep class com.mascotcapsule.** { *; }
-keepclassmembers class com.mascotcapsule.** { *; }
-keep class com.nokia.** { *; }
-keepclassmembers class com.nokia.** { *; }
-keep class com.siemens.** { *; }
-keepclassmembers class com.siemens.** { *; }
-keep class com.samsung.** { *; }
-keepclassmembers class com.samsung.** { *; }
-keep class com.sonyericsson.** { *; }
-keepclassmembers class com.sonyericsson.** { *; }
-keep class com.motorola.** { *; }
-keepclassmembers class com.motorola.** { *; }

# Keep Room entities, DAOs, and persisted configuration models
-keep class com.example.data.** { *; }
-keepclassmembers class com.example.data.** { *; }

# Keep Gamepad controller manager and JNI/reflective bridges
-keep class com.example.gamepad.** { *; }

-dontwarn com.example.j2me.**
-dontwarn org.objectweb.asm.**
-dontwarn com.android.dx.**

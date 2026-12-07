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

# Keep J2ME bytecode VM, MIDP runtime, M3G, MascotCapsule & Engine state
-keep class com.example.j2me.** { *; }
-keepclassmembers class com.example.j2me.** { *; }

# Keep Room entities, DAOs, and persisted configuration models
-keep class com.example.data.** { *; }
-keepclassmembers class com.example.data.** { *; }

# Keep Gamepad controller manager and JNI/reflective bridges
-keep class com.example.gamepad.** { *; }
-dontwarn com.example.j2me.**

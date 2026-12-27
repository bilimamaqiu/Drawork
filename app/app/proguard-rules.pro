# Drawork Mobile Release R8 / ProGuard keep rules
# Preserves all JNI native bridges, JS WebView bridges, WorkManager workers,
# OEM reflection helpers, and JSON/runtime libraries safely while shrinking dead code.

-dontwarn java.lang.invoke.**
-dontwarn javax.annotation.**
-dontwarn javax.management.**
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.**
-dontwarn org.ietf.jgss.**
-dontwarn com.sun.jna.**
-dontwarn org.eclipse.jgit.**
-dontwarn com.caoccao.javet.**
-dontwarn com.k2fsa.sherpa.onnx.**
-dontwarn com.google.errorprone.**
-dontwarn org.checkerframework.**
-dontwarn kotlin.annotations.jvm.**
-dontwarn com.google.api.client.http.**
-dontwarn org.joda.time.**

# Keep Kotlin metadata & coroutines
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-keep class kotlin.Metadata { *; }
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }

# 1. Sherpa-ONNX JNI native bridge (C++ JNI accesses fields/constructors/callbacks directly via FindClass/GetFieldID)
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep interface kotlin.jvm.functions.Function1 { *; }

# 2. Javet Node.js v26 JNI native bridge
-keep class com.caoccao.javet.** { *; }

# 3. Embedded CPython 3.13 JNI bridge
-keep class top.blmmq.drawork.phone.** { *; }

# 4. Embedded JGit (uses service providers & reflection)
-keep class org.eclipse.jgit.** { *; }

# 5. MLKit Barcode Scanning & CameraX
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-keep class androidx.camera.** { *; }

# 6. Android WebView @JavascriptInterface bridges (FloatingMiniBrowser & HeadlessWebBridge)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.dra.app.ui.kit.FloatingBrowserBridge { *; }
-keep class com.dra.app.ui.kit.DraWebJsBridge { *; }
-keep class com.dra.app.harness.HeadlessWebBridge { *; }
-keep class com.dra.app.harness.HeadlessWebBridge$* { *; }

# 7. Android Services, BroadcastReceivers, WorkManager Workers & AccessibilityService
-keep class com.dra.app.harness.DraAccessibilityService { *; }
-keep class com.dra.app.harness.DraAutomationWorker { *; }
-keep class com.dra.app.harness.AutomationAlarmReceiver { *; }
-keep class com.dra.app.harness.DruleAlarmReceiver { *; }
-keep class com.dra.app.harness.DrulePatrolWorker { *; }
-keep class com.dra.app.harness.DruleSentinelActionReceiver { *; }
-keep class com.dra.app.harness.DruleNotificationListenerService { *; }
-keep class com.dra.app.data.local.LocalRunService { *; }
-keep class com.dra.app.data.local.LocalRunStopReceiver { *; }
-keep class com.dra.app.data.local.IslandOverlayService { *; }
-keep class com.dra.app.DraApp { *; }
-keep class com.dra.app.MainActivity { *; }
-keep class com.dra.app.MiniBrowserActivity { *; }

# 8. Shizuku Provider & UserService Binder (Phone-use v2 VirtualDisplay daemon)
-keep class com.dra.app.harness.PhoneUseUserService { *; }
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }

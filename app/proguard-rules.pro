# Mi Parallel — R8 rules for the app module. The parallel-space runtime (:bcore) brings its own consumer rules.
-keepattributes SourceFile,LineNumberTable
# Hidden API bypass (reflection on framework classes).
-keep class org.lsposed.hiddenapibypass.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
# Device catalog parser / JSON helper (reflection-free, kept readable in stack traces).
-keep class com.milad.micloner.stub.Json { *; }
# WebView Leaflet map picker JavaScript bridge.
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**

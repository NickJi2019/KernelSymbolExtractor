# Backend service retention must come from the library artifacts.
-keep class io.github.nickji2019.kernelsymbolextractor.sample.android.CodeBackendSmoke {
    public static void verify();
    public static void verifyAsync();
}
# Instrumentation and the tested APK share the stdlib dependency. The AndroidX runner
# references its original names from the other APK, outside R8's application graph.
-keep class kotlin.** { *; }

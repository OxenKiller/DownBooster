# The source is public anyway, and readable names make crash reports useful.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
# Started by Shizuku through its name.
-keep class app.openbooster.HelperService { public <init>(...); }
# Kotlin's checks for callers written in Java, of which there are none. Smaller and slightly faster without.
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    static void checkNotNullParameter(...);
    static void checkNotNullExpressionValue(...);
    static void checkParameterIsNotNull(...);
}

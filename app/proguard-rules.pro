# Preserve framework Activity, Application, and JobService entry points
-keep public class * extends android.app.Activity {
    public <init>();
}
-keep public class * extends android.app.Application {
    public <init>();
}
-keep public class * extends android.app.job.JobService {
    public <init>();
}

# Preserve line numbers for clean crash diagnostics without exposing extra metadata
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Strip verbose/debug/info logs from release APKs
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Keep Kotlin intrinsics minimal and avoid noisy optional warnings
-dontwarn kotlin.annotations.**
-dontwarn org.jetbrains.annotations.**

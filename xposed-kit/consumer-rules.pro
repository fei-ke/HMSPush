# Keep the two API-specific adapters isolated. A modern entry must never acquire a
# de.robv.android.xposed reference through R8 inlining or class merging.
-keep class one.yufz.xposedkit.compat.legacy.** { *; }
-keep class one.yufz.xposedkit.compat.modern.** { *; }
-dontwarn io.github.libxposed.annotation.**

# Consumers may package both entry formats in one APK. Keep and rewrite both lists.
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}

# Keep legacy entry names stable because AGP may not pass assets/xposed_init to R8 for rewriting.
-keep,allowoptimization public class * implements de.robv.android.xposed.IXposedHookZygoteInit {
    public <init>();
}
-keep,allowoptimization public class * implements de.robv.android.xposed.IXposedHookLoadPackage {
    public <init>();
}
-keep,allowoptimization public class * implements de.robv.android.xposed.IXposedHookInitPackageResources {
    public <init>();
}

-adaptresourcefilecontents assets/xposed_init
-adaptresourcefilecontents META-INF/xposed/java_init.list

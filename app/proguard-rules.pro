# Tesbik release rules (R8 full mode).

# Keep source file names for readable crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# DataStore stores plain Preferences keys and values; no reflection is needed.
# Keep our data model enum names so persisted names remain stable if ever
# inspected via serialization tooling.
-keepclassmembers enum com.lyldz.tesbik.data.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Model classes are constructed by our own code only; keep members for safety
# with Compose stability/reflection-based tooling.
-keep class com.lyldz.tesbik.data.** { *; }

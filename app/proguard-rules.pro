# Keep annotations
-keepattributes *Annotation*

# Strip verbose/debug logs in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# Repackage & obfuscate internal classes
-repackageclasses 'o'
-allowaccessmodification

# R8 optimization rules for Simple Multi Alarm
# Jetpack Compose, Material3, Lifecycle, and AndroidX Core ship their own consumer rules.
# AndroidManifest components (Activities, BroadcastReceivers, Service) are auto-kept by AAPT2.

# Preserve stacktrace line numbers while anonymizing source file paths.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Release (R8) rules. The manifest-declared components (activity, services, receivers) are kept by AAPT rules,
# WorkManager workers are instantiated by class name from the manifest/Configuration, Glance and Compose ship
# their own consumer rules, and the code uses no reflection or annotation-based serialization.
# Keep line numbers so release stack traces stay readable.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# OkHttp 4.x optional TLS providers are referenced but not bundled.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# WorkManager stores a worker's class name in its database. Keep our workers' names stable so periodic work
# scheduled by one release still resolves after the app is updated to the next one.
-keepnames class * extends androidx.work.ListenableWorker

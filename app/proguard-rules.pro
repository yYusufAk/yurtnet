# Release (R8) rules. Most of what the app needs is kept by rules that ship with the libraries: manifest components
# (activity, services, receivers) by AAPT, WorkManager workers by work-runtime, Glance action callbacks by Glance,
# OkHttp's optional TLS providers by OkHttp. The code uses no reflection or annotation-based serialization.
# Keep line numbers so release stack traces stay readable (archive mapping.txt per release).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Glance records the widget's class name per receiver in its own storage. Keep the names stable so a widget placed
# by one release is still found by QuotaWidget().updateAll() after an update to the next one.
-keepnames class * extends androidx.glance.appwidget.GlanceAppWidget
-keepnames class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver

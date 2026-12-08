# Saved with Gson by field name (app list, caches, backups), so these must keep their names.
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
-keep class com.personal.omnistore.core.** { *; }
-keepclassmembers class com.personal.omnistore.data.** { <fields>; }
-keep class * extends com.google.gson.reflect.TypeToken

# The Google Play library is read through reflection (Gson) and protobuf, so it is left whole.
-keep class com.aurora.gplayapi.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.protobuf.**
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**

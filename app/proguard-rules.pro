# ProGuard / R8 rules for iOS Keyboard

# Input method service, activities, receivers and job services are kept through the
# manifest. Keep the data models that are (de)serialised or compared by field.
-keepclassmembers class org.iosclone.keyboard.emoji.** { *; }
-keepclassmembers class org.iosclone.keyboard.layout.** { *; }
-keepclassmembers class org.iosclone.keyboard.clipboard.** { *; }
-keepclassmembers enum org.iosclone.keyboard.** { *; }

# SharedPreferences only holds its listeners weakly. The field is what keeps one alive, but
# R8 sees a field nobody reads and drops it: changes made in Settings then went unnoticed.
-keepclassmembers class org.iosclone.keyboard.** { android.content.SharedPreferences$OnSharedPreferenceChangeListener *; }

# Coroutines debug metadata is not needed at runtime.
-dontwarn kotlinx.coroutines.debug.**

# Vosk / JNA use reflection and native callbacks.
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-dontwarn java.awt.**

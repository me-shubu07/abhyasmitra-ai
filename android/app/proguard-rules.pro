# Keep Gson DTO field names if minification is enabled in the future.
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.abhyasmitra.ai.data.remote.dto.** { *; }
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# kotlinx.serialization, OkHttp, Coil and Media3 ship their own consumer rules.

# The XR renderer calls these from native code.
-keep class com.google.ar.imp.** { *; }
-keep class com.google.androidxr.splitengine.** { *; }
# R8 drops a field that keeps the runtime's lifecycle owner alive, and the cinema then crashes the app.
-keep class androidx.xr.** { *; }

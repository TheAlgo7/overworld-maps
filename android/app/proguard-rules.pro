# R8 rules for Overworld's own code. The libraries bring their own (Ferrostar keeps JNA and its
# Rust bindings, MapLibre its native-facing classes, the Car App Library its protocol models).

# Crash reports from Play name real files and lines (Play reads the mapping file from the bundle).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Private fields read by name (car/TapThroughSurface.kt, map/BuildingShades.kt): renamed, the
# lookup throws and car taps or the GTA VI building shades quietly stop working.
-keepclassmembers class com.rallista.car.app.compose.ComposableScreen {
    private *** surfaceCallback;
}
-keepclassmembers class org.maplibre.compose.sources.VectorSource {
    *** impl;
}
# The native building query called by name (map/BuildingQuery.kt).
-keepclassmembers class org.maplibre.android.style.sources.VectorSource {
    native <methods>;
}

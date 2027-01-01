# Keep AppWidget/Service entry points (referenced from the manifest, kept by AAPT rules).

# Shizuku starts the live wallpaper capture service by name in its own process.
-keep class dev.dawnofwar911.enhancedfeed.blur.WallpaperCaptureService { <init>(); }
-keep class dev.dawnofwar911.enhancedfeed.blur.IWallpaperCapture** { *; }

# ML Kit (story Translate, language id) finds its components through the manifest's
# com.google.firebase.components:* entries and creates each registrar by reflection with its no-arg
# constructor. R8 removed those constructors (nightly 193 logged "Could not instantiate ...Registrar
# NoSuchMethodException <init> []"), so Translate's components never registered in release builds.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.mlkit.**.*Registrar { <init>(); }
-keep class com.google.mlkit.common.internal.MlKitComponentDiscoveryService { <init>(); }

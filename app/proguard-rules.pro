# Keep AppWidget/Service entry points (referenced from the manifest, kept by AAPT rules).

# Shizuku starts the live wallpaper capture service by name in its own process.
-keep class dev.dawnofwar911.enhancedfeed.blur.WallpaperCaptureService { <init>(); }
-keep class dev.dawnofwar911.enhancedfeed.blur.IWallpaperCapture** { *; }

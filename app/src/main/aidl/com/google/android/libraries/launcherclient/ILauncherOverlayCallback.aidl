// Launcher overlay client protocol, copied unchanged from Origami (fold-launcher,
// lawnchair/aidl/com/google/android/libraries/launcherclient). Licensed under the Apache License 2.0.
package com.google.android.libraries.launcherclient;

interface ILauncherOverlayCallback {

    oneway void overlayScrollChanged(float progress);

    oneway void overlayStatusChanged(int status);

}

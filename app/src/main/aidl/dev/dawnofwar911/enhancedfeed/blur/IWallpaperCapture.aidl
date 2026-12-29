/*
 * Copyright 2026, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedfeed.blur;

import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;

/** Runs in a privileged process (Shizuku) that can read the wallpaper window. Ported from Origami. */
interface IWallpaperCapture {
    /** The wallpaper window as shown now, scaled down to at most maxWidth wide, or null. */
    Bitmap capture(int maxWidth) = 1;

    /**
     * The current wallpaper frame from a mirror of its layer, width by height scaled by scale,
     * as a GPU buffer shared with the caller. Null when the device can't (API 30 and lower).
     */
    HardwareBuffer captureFrame(int width, int height, float scale) = 2;

    /** Shizuku calls this to stop the service. */
    void destroy() = 16777114;
}

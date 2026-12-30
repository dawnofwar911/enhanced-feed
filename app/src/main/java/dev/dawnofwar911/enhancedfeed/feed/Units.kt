/*
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Feed changes)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedfeed.feed

import kotlin.math.roundToInt

/**
 * Settings › Look › Units & formats: how times and temperatures read in the feed (the strip's
 * kick-off, session and rain times, the weather pill and the header's temperature). Both follow the
 * phone by default. Stored in FeedStore's "fold_feed" file as `time_format` and `temperature_unit`.
 * Pure Kotlin, unit tested on the JVM (UnitsTest).
 */
enum class TimeFormat(val key: String) {
    /** The phone's 24-hour setting (Settings › Date and time). */
    PHONE("phone"),
    H12("12"),
    H24("24"),
    ;

    companion object {
        fun fromKey(key: String?): TimeFormat = entries.firstOrNull { it.key == key } ?: PHONE
    }
}

enum class TemperatureUnit(val key: String) {
    /** The phone's regional preference (Android 14+), else its locale's usual unit. */
    PHONE("phone"),
    CELSIUS("c"),
    FAHRENHEIT("f"),
    ;

    companion object {
        fun fromKey(key: String?): TemperatureUnit = entries.firstOrNull { it.key == key } ?: PHONE
    }
}

data class UnitsSettings(
    val time: TimeFormat = TimeFormat.PHONE,
    val temperature: TemperatureUnit = TemperatureUnit.PHONE,
)

object Units {
    /** Whether times read 24-hour: the setting, or the phone's when it follows the phone. */
    fun use24Hour(format: TimeFormat, phone24: Boolean): Boolean = when (format) {
        TimeFormat.PHONE -> phone24
        TimeFormat.H12 -> false
        TimeFormat.H24 -> true
    }

    /** The skeleton for DateFormat.getBestDateTimePattern: the locale decides order and the AM/PM marker. */
    fun timeSkeleton(use24: Boolean): String = if (use24) "Hm" else "hm"

    /**
     * Celsius or Fahrenheit. [phoneUnit] is androidx LocalePreferences.getTemperatureUnit()
     * ("celsius", "fahrenhe", "kelvin", or "" when unknown); kelvin and unknown read as Celsius.
     */
    fun resolve(unit: TemperatureUnit, phoneUnit: String?): TemperatureUnit = when (unit) {
        TemperatureUnit.PHONE -> if (phoneUnit?.startsWith("fahrenhe") == true) TemperatureUnit.FAHRENHEIT else TemperatureUnit.CELSIUS
        else -> unit
    }

    /** A whole-degree temperature from Celsius in [unit] (already resolved). */
    fun degrees(celsius: Int, unit: TemperatureUnit): Int =
        if (unit == TemperatureUnit.FAHRENHEIT) (celsius * 9.0 / 5.0 + 32.0).roundToInt() else celsius

    /** "12°" in the resolved unit (the feed shows no letter, as before). */
    fun temperature(celsius: Int, unit: TemperatureUnit): String = "${degrees(celsius, unit)}\u00B0"
}

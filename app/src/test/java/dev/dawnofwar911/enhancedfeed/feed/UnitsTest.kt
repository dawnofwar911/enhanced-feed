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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnitsTest {
    @Test
    fun timeFollowsThePhoneUnlessSet() {
        assertTrue(Units.use24Hour(TimeFormat.PHONE, phone24 = true))
        assertFalse(Units.use24Hour(TimeFormat.PHONE, phone24 = false))
        assertFalse(Units.use24Hour(TimeFormat.H12, phone24 = true))
        assertTrue(Units.use24Hour(TimeFormat.H24, phone24 = false))
        assertEquals("Hm", Units.timeSkeleton(true))
        assertEquals("hm", Units.timeSkeleton(false))
    }

    @Test
    fun temperatureFollowsThePhoneUnlessSet() {
        assertEquals(TemperatureUnit.FAHRENHEIT, Units.resolve(TemperatureUnit.PHONE, "fahrenhe"))
        assertEquals(TemperatureUnit.CELSIUS, Units.resolve(TemperatureUnit.PHONE, "celsius"))
        assertEquals(TemperatureUnit.CELSIUS, Units.resolve(TemperatureUnit.PHONE, ""))
        assertEquals(TemperatureUnit.CELSIUS, Units.resolve(TemperatureUnit.PHONE, null))
        assertEquals(TemperatureUnit.FAHRENHEIT, Units.resolve(TemperatureUnit.FAHRENHEIT, "celsius"))
        assertEquals(TemperatureUnit.CELSIUS, Units.resolve(TemperatureUnit.CELSIUS, "fahrenhe"))
    }

    @Test
    fun fahrenheitConversionRounds() {
        assertEquals(32, Units.degrees(0, TemperatureUnit.FAHRENHEIT))
        assertEquals(212, Units.degrees(100, TemperatureUnit.FAHRENHEIT))
        assertEquals(-40, Units.degrees(-40, TemperatureUnit.FAHRENHEIT))
        assertEquals(70, Units.degrees(21, TemperatureUnit.FAHRENHEIT))
        assertEquals(21, Units.degrees(21, TemperatureUnit.CELSIUS))
        assertEquals("70\u00B0", Units.temperature(21, TemperatureUnit.FAHRENHEIT))
    }

    @Test
    fun keysRoundTripAndDefaultToPhone() {
        for (f in TimeFormat.entries) assertEquals(f, TimeFormat.fromKey(f.key))
        for (u in TemperatureUnit.entries) assertEquals(u, TemperatureUnit.fromKey(u.key))
        assertEquals(TimeFormat.PHONE, TimeFormat.fromKey(null))
        assertEquals(TemperatureUnit.PHONE, TemperatureUnit.fromKey("kelvin"))
    }
}

/*
 * Copyright (C) 2026 dawnofwar911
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

/**
 * Settings › Look › Reading comfort: the size of card titles and summaries. Stored by [key] in
 * FeedStore ("text_size"); anything unknown reads as [DEFAULT].
 */
enum class TextSize(val key: String, val scale: Float) {
    SMALL("small", 0.9f),
    DEFAULT("default", 1f),
    LARGE("large", 1.15f),
    ;

    companion object {
        fun fromKey(key: String?): TextSize = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * Settings › Look › Reading & touch › Font: the typeface of card titles and summaries. [ATKINSON] is
 * Atkinson Hyperlegible (Braille Institute, SIL OFL 1.1, res/font), drawn so similar letters and
 * figures (I l 1, O 0, b d) are easy to tell apart. Stored by [key] ("reading_font").
 */
enum class ReadingFont(val key: String) {
    DEFAULT("default"),
    ATKINSON("atkinson"),
    ;

    companion object {
        fun fromKey(key: String?): ReadingFont = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * Settings › Look › Reading & touch › Line spacing: extra space between the lines of card titles and
 * summaries, as a factor on their line height. Stored by [key] ("line_spacing").
 */
enum class LineSpacing(val key: String, val factor: Float) {
    DEFAULT("default", 1f),
    RELAXED("relaxed", 1.2f),
    LOOSE("loose", 1.4f),
    ;

    companion object {
        fun fromKey(key: String?): LineSpacing = entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

/**
 * How story cards are set: text size, font, line spacing and the high-contrast reading mode (full
 * strength text on opaque cards). Pure, tested in ReadingStyleTest.
 */
data class ReadingStyle(
    val size: TextSize = TextSize.DEFAULT,
    val font: ReadingFont = ReadingFont.DEFAULT,
    val spacing: LineSpacing = LineSpacing.DEFAULT,
    val highContrast: Boolean = false,
) {
    /** A font size in sp after Text size. */
    fun fontSize(base: Float): Float = base * size.scale

    /**
     * A line height in sp after Text size and Line spacing, never tighter than the scaled font size
     * itself (so lines can't overlap whatever the base).
     */
    fun lineHeight(baseFont: Float, baseLine: Float): Float =
        maxOf(baseLine * size.scale * spacing.factor, fontSize(baseFont))
}

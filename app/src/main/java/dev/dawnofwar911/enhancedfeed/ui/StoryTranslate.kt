/*
 * Copyright (C) 2027 dawnofwar911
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
package dev.dawnofwar911.enhancedfeed.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import dev.dawnofwar911.enhancedfeed.feed.FeedImages
import dev.dawnofwar911.enhancedfeed.feed.FeedItem
import dev.dawnofwar911.enhancedfeed.feed.StoryLanguage
import java.util.Locale

/**
 * A story menu's "Translate": the app translates nothing itself. In order, the headline and summary
 * go to the phone's translation app (Android's ACTION_TRANSLATE, then ACTION_PROCESS_TEXT to a
 * translation app that offers it, such as Google Translate), else the article opens through Google
 * Translate's web page in the browser, into the app's language. The manifest's <queries> lets the
 * app see those apps.
 */
internal fun translateStory(context: Context, host: FeedHost, item: FeedItem, appLanguage: String?) {
    val pm = context.packageManager
    val text = StoryLanguage.handOffText(item.title, item.summary)

    val translate = Intent(Intent.ACTION_TRANSLATE).putExtra(Intent.EXTRA_TEXT, text)
    if (pm.resolveActivity(translate, PackageManager.MATCH_DEFAULT_ONLY) != null) {
        runCatching { host.startActivityFromFeed(translate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        return
    }

    val process = Intent(Intent.ACTION_PROCESS_TEXT)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
        .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
    val translator = runCatching { pm.queryIntentActivities(process, PackageManager.MATCH_DEFAULT_ONLY) }.getOrDefault(emptyList())
        .firstOrNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@firstOrNull false
            pkg in TRANSLATION_APPS || runCatching { info.loadLabel(pm).toString() }.getOrDefault("").let(::soundsLikeTranslate)
        }
    if (translator != null) {
        process.setClassName(translator.activityInfo.packageName, translator.activityInfo.name)
        runCatching { host.startActivityFromFeed(process.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        return
    }

    host.openUrl(StoryLanguage.webTranslateUrl(FeedImages.shareLink(item), appLanguage))
}

/** Translation apps whose "Translate" text action takes the story (Google, Microsoft, DeepL, Papago, Yandex). */
private val TRANSLATION_APPS = setOf(
    "com.google.android.apps.translate",
    "com.microsoft.translator",
    "com.deepl.mobiletranslator",
    "com.naver.labs.translator",
    "ru.yandex.translate",
)

/** A text action labelled "Translate" in one of the app's languages. */
private fun soundsLikeTranslate(label: String): Boolean {
    val l = label.lowercase(Locale.ROOT)
    return listOf("translat", "übersetz", "tradu", "vertaal", "tłumacz").any { it in l }
}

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

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

/**
 * On-device story translation with Google ML Kit (free, no account; models aren't fetched through
 * Play services, so it doesn't depend on the Play Store install): Language
 * Identification has its model bundled in the APK; each Translation language model (about 30 MB)
 * is downloaded from Google the first time it's needed, on Wi-Fi only unless Look › Reading & touch
 * › "Download languages on mobile data" is on, then kept in the app's storage until "Remove
 * downloaded languages". Story text never leaves the phone; ML Kit itself sends Google anonymous
 * diagnostics (device model, app version, languages used, timings; see
 * developers.google.com/ml-kit/android-data-disclosure), only once Translate is used (the clients
 * are created on a story menu's first open). Decisions are in [StoryLanguage].
 */
object StoryTranslator {
    /** Why a translation couldn't be made. */
    class Failure(val reason: Reason) : Exception(reason.name)

    enum class Reason { UNSUPPORTED, NEEDS_WIFI, DOWNLOAD_FAILED, FAILED }

    private const val DOWNLOAD_TIMEOUT_MS = 180_000L
    private val identified = ConcurrentHashMap<String, String>()
    private val languageId by lazy { LanguageIdentification.getClient() }

    /** The story's language as a BCP-47 tag, or null when undetermined; remembered per story. */
    suspend fun identify(id: String, title: String, summary: String?): String? {
        identified[id]?.let { return it.ifEmpty { null } }
        val tag = runCatching { languageId.identifyLanguage(StoryLanguage.sample(title, summary)).await() }.getOrNull()
        val result = tag?.takeIf { StoryLanguage.base(it) != null && TranslateLanguage.fromLanguageTag(it) != null }
        if (identified.size > 500) identified.clear()
        identified[id] = result ?: ""
        return result
    }

    /** Translates [texts] from [from] to [to] (BCP-47 tags), downloading the models if allowed. */
    suspend fun translate(context: Context, texts: List<String>, from: String, to: String, mobileData: Boolean): List<String> {
        val source = TranslateLanguage.fromLanguageTag(from) ?: throw Failure(Reason.UNSUPPORTED)
        val target = TranslateLanguage.fromLanguageTag(to) ?: throw Failure(Reason.UNSUPPORTED)
        val manager = RemoteModelManager.getInstance()
        val needed = listOf(source, target).filter { it != TranslateLanguage.ENGLISH }.map { TranslateRemoteModel.Builder(it).build() }
        val missing = needed.filter { runCatching { !manager.isModelDownloaded(it).await() }.getOrDefault(true) }
        if (missing.isNotEmpty() && !mobileData && !onUnmeteredNetwork(context)) throw Failure(Reason.NEEDS_WIFI)
        val client = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
        try {
            if (missing.isNotEmpty()) {
                val conditions = if (mobileData) DownloadConditions.Builder().build() else DownloadConditions.Builder().requireWifi().build()
                try {
                    withTimeout(DOWNLOAD_TIMEOUT_MS) { client.downloadModelIfNeeded(conditions).await() }
                } catch (e: Exception) {
                    throw Failure(Reason.DOWNLOAD_FAILED)
                }
            }
            return try {
                texts.map { if (it.isBlank()) it else client.translate(it).await() }
            } catch (e: Exception) {
                throw Failure(Reason.FAILED)
            }
        } finally {
            client.close()
        }
    }

    /** How many translation languages are downloaded (English is built in and not counted). */
    suspend fun downloadedCount(): Int = runCatching {
        RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java).await()
            .count { it.language != TranslateLanguage.ENGLISH }
    }.getOrDefault(0)

    /** Deletes every downloaded translation language; returns how many were removed. */
    suspend fun removeDownloaded(): Int {
        val manager = RemoteModelManager.getInstance()
        val models = runCatching { manager.getDownloadedModels(TranslateRemoteModel::class.java).await() }.getOrDefault(emptySet())
        var removed = 0
        for (m in models) {
            if (m.language == TranslateLanguage.ENGLISH) continue
            if (runCatching { manager.deleteDownloadedModel(m).await() }.isSuccess) removed++
        }
        return removed
    }

    private fun onUnmeteredNetwork(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
        addOnCanceledListener { cont.cancel() }
    }
}

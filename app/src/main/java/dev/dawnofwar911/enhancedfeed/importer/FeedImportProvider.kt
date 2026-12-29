/*
 * Copyright (c) 2024, Lawnchair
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

package dev.dawnofwar911.enhancedfeed.importer

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Log

/**
 * import_settings (docs/LAUNCHER_INTEGRATION.md, section 6): an exported provider with one
 * call() method, so Origami can hand over its built-in feed's state and get the report back in the
 * same call. Exported without a permission, because the check is the caller's signing
 * certificate ([ImportTrust], hasSigningCertificate on the calling UID's packages); anyone else
 * gets a refusal. No rows: query/insert/update/delete do nothing.
 *
 * ```
 * val report = context.contentResolver.call(
 *     Uri.parse("content://dev.dawnofwar911.enhancedfeed.import"), "import_settings", null, extras)
 * ```
 */
class FeedImportProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != FeedImporter.METHOD_IMPORT_SETTINGS) return null
        val context = context ?: return null
        // Who is asking, before the identity is cleared
        val uid = Binder.getCallingUid()
        val caller = trustedPackage(context.packageManager, uid)
        if (caller == null || extras == null) {
            Log.i(TAG, "import_settings refused (uid $uid)")
            return FeedImporter.refusedBundle()
        }
        val token = Binder.clearCallingIdentity()
        return try {
            runCatching { FeedImporter.reportBundle(FeedImporter.import(context, caller, extras)) }
                .onFailure { Log.w(TAG, "import_settings failed: ${it.javaClass.simpleName}") }
                .getOrElse { FeedImporter.refusedBundle() }
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    /** The package of [uid] signed with an [ImportTrust.TRUSTED] certificate (v3 lineage followed), or null. */
    private fun trustedPackage(pm: PackageManager, uid: Int): String? {
        val token = Binder.clearCallingIdentity()
        try {
            val packages = pm.getPackagesForUid(uid)?.toList().orEmpty()
            return packages.firstOrNull { pkg ->
                ImportTrust.TRUSTED[pkg].orEmpty().any { hash ->
                    runCatching { pm.hasSigningCertificate(pkg, ImportTrust.bytes(hash), PackageManager.CERT_INPUT_SHA256) }
                        .getOrDefault(false)
                }
            }
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val TAG = "FeedImport"
    }
}

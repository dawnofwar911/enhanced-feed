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

import dev.dawnofwar911.core.protocol.Packages
import java.util.Locale

/**
 * import_settings (docs/LAUNCHER_INTEGRATION.md, section 6): who may hand Enhanced Feed Origami's
 * feed state. The same pins as Enhanced Glance's set_host_key / import_settings (HostKeyPolicy
 * there): Origami's package, signed with its release certificate, checked with
 * PackageManager.hasSigningCertificate(package, sha256, CERT_INPUT_SHA256), which follows the APK
 * Signature Scheme v3 rotation lineage. Pure logic so it can be unit tested.
 */
object ImportTrust {
    /** Origami's package (the "fold" flavour of dawnofwar911/origami). */
    const val ORIGAMI_PACKAGE = Packages.ORIGAMI

    /**
     * Origami's signing certificate `origami-release` (alias `origami`, CN=Origami, O=dawnofwar911),
     * SHA-256 71:16:A6:5A:30:DD:2C:CF:3C:D3:69:6C:65:73:F3:73:C7:A5:B5:FF:46:4D:81:6F:58:47:68:92:A6:DE:0F:FF.
     * The v3 signer since Origami PR #34 (`4c6afaf`).
     */
    const val ORIGAMI_RELEASE_SHA256 = "7116A65A30DD2CCF3CD3696C6573F373C7A5B5FF464D816F58476892A6DE0FFF"

    /**
     * TEMPORARY. Origami's retired, public CI certificate `fold-ci` (CN=Fold Launcher CI), SHA-256
     * C7:77:03:D6:AC:E6:DE:1F:3A:4D:9F:18:7D:47:64:98:70:20:54:F7:AC:03:49:F4:EB:3D:E2:6B:D9:EA:DB:2E,
     * for Origami builds from before the rotation. Its keystore and password are public.
     *
     * TODO(origami-key-rotation): set [ACCEPT_LEGACY_ORIGAMI_CI_CERT] to false and delete this once
     * one more Origami release after `4c6afaf` has shipped, together with Enhanced Glance's
     * HostKeyPolicy.ORIGAMI_LEGACY_CI_SHA256. Also update docs/LAUNCHER_INTEGRATION.md section 6.
     */
    const val ORIGAMI_LEGACY_CI_SHA256 = "C77703D6ACE6DE1F3A4D9F187D476498702054F7AC0349F4EB3DE26BD9EADB2E"

    /** TEMPORARY switch for [ORIGAMI_LEGACY_CI_SHA256]; see its TODO. */
    const val ACCEPT_LEGACY_ORIGAMI_CI_CERT = true

    /** Package to the SHA-256 certificates (uppercase hex) it must be signed with. */
    val TRUSTED: Map<String, Set<String>> = mapOf(
        ORIGAMI_PACKAGE to buildSet {
            add(ORIGAMI_RELEASE_SHA256)
            if (ACCEPT_LEGACY_ORIGAMI_CI_CERT) add(ORIGAMI_LEGACY_CI_SHA256)
        },
    )

    /** "c7:77:03…" or "C77703…" to "C77703…"; null when it is not a SHA-256. */
    fun normalizeSha256(hash: String): String? {
        val hex = hash.filterNot { it == ':' || it.isWhitespace() }.uppercase(Locale.ROOT)
        return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'A'..'F' } }
    }

    /** The bytes of a SHA-256 hex string, for PackageManager.hasSigningCertificate. */
    fun bytes(sha256: String): ByteArray {
        val hex = requireNotNull(normalizeSha256(sha256)) { "Not a SHA-256" }
        return ByteArray(32) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
}

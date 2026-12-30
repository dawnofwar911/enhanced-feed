# Enhanced Feed signing keys

Enhanced Feed (package `dev.dawnofwar911.enhancedfeed`) is signed with
[APK Signature Scheme v3 key rotation](https://source.android.com/docs/security/features/apksigning/v3#key-rotation)
(the same scheme as Origami), so builds already on a phone keep updating in place while only the
current, private key can sign an update.

**No key is in git.** Every signing file lives only in GitHub Actions secrets (base64); CI decodes
them into `$RUNNER_TEMP` for the build and deletes them afterwards.

| Key / file | Alias | Actions secrets | Role | Certificate SHA-256 |
|---|---|---|---|---|
| `ci.p12` | `feed` | none (removed) | **Retired, compromised.** Original CI key (CN=Enhanced Feed CI), once committed to this repo. Lineage entry #1, rollback disabled. | `53:43:1B:B1:CE:AC:F6:F2:89:47:B0:36:D0:DE:CF:AD:95:F7:4D:CD:8F:8D:8E:DD:9E:90:83:E9:EA:3B:99:25` |
| `feed-release.p12` | `feed-release` | none (removed) | **Retired, compromised.** Release key Dec 2026 (CN=Enhanced Feed); an encrypted copy was once committed to this repo. Lineage entry #2, rollback disabled. | `51:D5:68:8B:77:5C:21:3A:6A:B4:F8:75:9C:80:15:FF:06:1B:33:5D:0A:40:2D:0E:F3:9A:F7:4C:33:70:A1:8C` |
| `feed-release-2.p12` | `feed-release-2` | `FEED_RELEASE2_KEYSTORE_B64`, password `FEED_RELEASE2_KEY_PASSWORD` | **Current** signing key (RSA 4096, CN=Enhanced Feed, O=dawnofwar911, valid to 2059). The only v3 signer. Never committed. | `E0:F1:B0:4F:5B:C5:EA:D9:39:4D:67:96:3C:63:42:D5:AB:1D:B2:8D:00:21:74:A6:A2:92:E1:BA:77:51:34:C7` |
| `lineage2.bin` | | `FEED_LINEAGE2_B64` | Proof-of-rotation lineage `ci` → `feed-release` → `feed-release-2` (rollback disabled on both retired keys; installed-data, shared-UID, permission and auth kept). Not secret (every APK carries it), kept with the key so they move together. | |

## History

- 29 Dec 2026: builds rotated from the committed `ci.p12` to `feed-release` (v2 by `ci`, v3 by
  `feed-release`).
- 30 Dec 2026: the keystores moved out of the tree into Actions secrets. When the repo became public,
  the earlier commits that had added `ci.p12` and `feed-release.p12` were still reachable in its
  history, so both private keys must be treated as exposed.
- 30 Dec 2026: rotated again to the new `feed-release-2` key (generated outside the repo, never
  committed), signing switched to v3 only, and the key files were purged from the repo's history.

## How CI signs (`.github/workflows/build.yml`, `release.yml`)

1. "Decode signing keys" writes `release.p12` and `lineage.bin` from the secrets into
   `$RUNNER_TEMP/signing` (mode 600). Any event other than a pull request (a push to `main`, a tag,
   a manual run) **fails right there** when a secret is missing.
2. Gradle builds the release APK signed with the debug key (no `keystore.properties`).
3. "Sign APK" re-signs it with `apksigner sign --ks release.p12 --lineage lineage.bin
   --min-sdk-version 31 --rotation-min-sdk-version 28 --v1-signing-enabled false
   --v2-signing-enabled false --v3-signing-enabled true`: **v3 only**. v1/v2 stay off because
   apksigner would sign them with the oldest key of the lineage (the retired `ci`); minSdk is 31, so
   every supported device reads v3.
4. The build fails unless `apksigner verify --print-certs` shows exactly one signer,
   `feed-release-2`, no v2 signature, and `apksigner lineage` on the APK lists `ci` → `feed-release` →
   `feed-release-2` with rollback disabled on both retired keys and installed-data kept on
   `feed-release`. The three SHA-256s go in the job summary.
5. "Remove decoded signing keys" deletes them again, whatever happened.

An installed build signed with `feed-release` (or `ci`) accepts the new build because the lineage
proves the hand-over. Because both retired keys lost the rollback capability, **an APK signed with
`ci.p12` or `feed-release.p12` can no longer update Enhanced Feed** once a phone has a release-2 build.
The in-app updater (Settings › About › Updates) accepts an APK when it is signed by `feed-release-2`
or when its lineage contains the certificate the install is currently signed with.

## Keeping the key safe

- Actions secrets are write-only: GitHub never shows them again. The owner keeps an offline copy of
  `feed-release-2.p12`, `lineage2.bin` and the password in a password manager. Losing the key or its
  password means losing the ability to ship updates that install in place.
- Never put a key, its base64 or a password in the repo, a log or a command-line literal (the
  workflow passes passwords with `--ks-pass env:...`).
- To replace a secret: `base64 -w0 feed-release-2.p12` and store it as `FEED_RELEASE2_KEYSTORE_B64`
  (Settings → Secrets and variables → Actions, or the API with a sealed-box-encrypted value).

## Builds without the secrets

Pull requests from forks don't get repository secrets. Those builds warn and stay signed with the
debug key: the APK will **not** install over Enhanced Feed. That is expected. Anything else without
the secrets fails, so the nightly and stable releases are never debug-signed.

## Launcher whitelists (`FeedBridge`)

Lawnchair's and Origami's `FeedBridge` match `Signature.hashCode()` against
`signingInfo.signingCertificateHistory` (Android 9+). That history still contains the retired
certificates (`ci` `0xa5fc8e14`, `feed-release` `0x25353b74`), so old whitelist entries keep
matching, but both keys are retired and were public: a launcher should trust the **current**
certificate, ideally with
`PackageManager.hasSigningCertificate("dev.dawnofwar911.enhancedfeed", <SHA-256 bytes of feed-release-2>, CERT_INPUT_SHA256)`
(follows the lineage). If it keeps the hash-code scheme, the `feed-release-2` certificate's
`Signature.hashCode()` is **`0xbdd3a223`**.

## Rotating again

Extend the lineage with the current key as the old signer
(`apksigner rotate --in lineage2.bin --out lineage3.bin --old-signer --ks feed-release-2.p12 ...
--set-rollback false --new-signer --ks <next key> ...`), store the new key, its password and the new
lineage as secrets, and switch the signer and the expected digests in both workflows. The private
key of an old signer is needed for this, so it can be done in a one-off workflow that reads it from
the secrets. Never start a fresh lineage: installs would refuse the update.

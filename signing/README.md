# Enhanced Feed signing keys

Enhanced Feed (package `dev.dawnofwar911.enhancedfeed`) is signed with two keys, using
[APK Signature Scheme v3 key rotation](https://source.android.com/docs/security/features/apksigning/v3#key-rotation)
(the same scheme as Origami, dawnofwar911/origami PR #34), so installed builds keep updating in place
while the key that matters is a private one.

**No key material is in the repo.** Since December 2026 the keystores and the lineage are GitHub
Actions secrets (base64), decoded into the runner's temp directory at build time and deleted after
signing. They were committed before (until `70e86e5`); see "Why no rotation" below.

| Key | Alias | Secret(s) | Role | Certificate SHA-256 |
|---|---|---|---|---|
| `ci.p12` | `feed` | `FEED_CI_P12_B64`, password `FEED_CI_KEY_PASSWORD` | **Retired.** Original CI key (CN=Enhanced Feed CI). Still signs v2 so older installs accept the APK, and is the first entry of the rotation lineage, with rollback disabled. | `53:43:1B:B1:CE:AC:F6:F2:89:47:B0:36:D0:DE:CF:AD:95:F7:4D:CD:8F:8D:8E:DD:9E:90:83:E9:EA:3B:99:25` |
| `feed-release.p12` | `feed-release` | `FEED_RELEASE_P12_B64`, password `FEED_KEY_PASSWORD` | **Current** signing key (RSA 4096, CN=Enhanced Feed, O=dawnofwar911, valid to 2054). v3 signer. | `51:D5:68:8B:77:5C:21:3A:6A:B4:F8:75:9C:80:15:FF:06:1B:33:5D:0A:40:2D:0E:F3:9A:F7:4C:33:70:A1:8C` |
| `lineage.bin` | | `FEED_LINEAGE_B64` | Proof-of-rotation lineage `ci` → `feed-release` (made with `apksigner rotate --set-rollback false`). Not secret (every APK carries it), kept with the keys so they move together. | |

## How CI signs (`.github/workflows/build.yml`)

1. "Write signing config" decodes the three secrets into `$RUNNER_TEMP/signing/` and writes
   `keystore.properties` (gitignored) pointing at `ci.p12`.
2. Gradle signs the release APK with `ci.p12` (v2; minSdk is 31, so no v1).
3. "Rotate signing key (v3 lineage)" checks that the lineage runs `ci` → `feed-release`, then
   re-signs with `apksigner sign <ci> --next-signer <feed-release> --lineage lineage.bin
   --rotation-min-sdk-version 28`. Result: v2 signed by `ci`, v3 signed by `feed-release` carrying
   the lineage.
4. The build fails unless `apksigner verify --print-certs` shows the v3 signer is `feed-release`,
   the v2 signer (API 26-27 pass) is `ci`, and `apksigner lineage` on the APK starts at `ci`
   (rollback disabled) and hands over to `feed-release`. Both SHA-256s go in the job summary.
5. "Delete signing material" removes the decoded files and `keystore.properties` (always runs).

The installed build accepts rotated builds because the lineage proves `ci` handed over, and since
`ci` lost the rollback capability, **an APK signed only with `ci.p12` can't update Enhanced Feed**.

## Builds without the secrets

Pull requests from forks don't get repository secrets. Those builds don't fail: the release APK is
signed with the runner's throwaway debug key (not rotated) and the job warns that it will **not**
install over Enhanced Feed. A push to `main` without the secrets fails instead, so the nightly is
never debug-signed. Pull requests from branches of this repo get the secrets and are signed like
`main`.

## Why no rotation after moving the keys out of git

The repo has been private since it was created (2026-12-29) and was never public (GitHub API:
`visibility: private`, no `PublicEvent` in the repo's event history), so the keystores in its
history were only ever readable by its owner and the Hark GitHub App. `feed-release.p12` is also
PKCS12-encrypted (AES-256-CBC, PBKDF2-HMAC-SHA256) with a password that was never committed. A new
key would change the certificate pinned by Origami and origami-core (`SigningPins`) and need another
lineage step, for no security gain. So the keys were moved out of the tree without rotating; the
history keeps old copies, which is acceptable for a private repo. **If the repo is ever made public,
rotate first** (extend the lineage to a new key, below) and purge history.

## Where the secrets live

- GitHub Actions secrets of this repo (above). The `FEED_KEY_PASSWORD` is also in the owner's password
  vault. Never put any of them in the repo, a log or a command line literal (the workflow passes
  passwords with `--ks-pass env:...`).
- Losing `feed-release.p12` or its password means losing the ability to ship updates that install in
  place. Keep a copy outside GitHub (the vault).
- To update a secret, base64 the file (`base64 -w0 feed-release.p12`) and set it with
  `gh secret set FEED_RELEASE_P12_B64` or the repo's Settings → Secrets and variables → Actions.

## Launcher whitelists (`FeedBridge`)

Lawnchair's and Origami's `FeedBridge` match `Signature.hashCode()` against
`signingInfo.signingCertificateHistory` (Android 9+), which includes the retired `ci.p12`
certificate (`0xa5fc8e14`), so the existing whitelist entry keeps matching rotated builds. A
launcher should trust the **new** certificate instead, ideally with
`PackageManager.hasSigningCertificate("dev.dawnofwar911.enhancedfeed", <SHA-256 bytes of feed-release>, CERT_INPUT_SHA256)`
(follows the lineage). If it keeps the hash-code scheme, the `feed-release` certificate's
`Signature.hashCode()` is **`0x25353b74`** (computed as in docs/PLAN.md).

## Rotating again

Decode the lineage and keys from the vault or secrets, extend the lineage
(`apksigner rotate --in lineage.bin --old-signer <feed-release> --new-signer <next key> --out lineage2.bin`),
store the new files as secrets and keep signing with every key in order (`--next-signer` for each).
Never start a fresh lineage from `ci.p12`.

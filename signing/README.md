# Enhanced Feed signing keys

Enhanced Feed (package `dev.dawnofwar911.enhancedfeed`) is signed with two keys, using
[APK Signature Scheme v3 key rotation](https://source.android.com/docs/security/features/apksigning/v3#key-rotation)
(the same scheme as Origami, dawnofwar911/origami PR #34), so installed builds keep updating in place
while the key that matters is a private one.

| File | Alias | Password | Role | Certificate SHA-256 |
|---|---|---|---|---|
| `ci.p12` | `feed` | `enhancedfeed` (public) | **Retired.** Original CI key (CN=Enhanced Feed CI). Still signs v1/v2 so older installs accept the APK, and is the first entry of the rotation lineage, with rollback disabled. | `53:43:1B:B1:CE:AC:F6:F2:89:47:B0:36:D0:DE:CF:AD:95:F7:4D:CD:8F:8D:8E:DD:9E:90:83:E9:EA:3B:99:25` |
| `feed-release.p12` | `feed-release` | private, see below | **Current** signing key (RSA 4096, CN=Enhanced Feed, O=dawnofwar911, valid to 2054). v3 signer. | `51:D5:68:8B:77:5C:21:3A:6A:B4:F8:75:9C:80:15:FF:06:1B:33:5D:0A:40:2D:0E:F3:9A:F7:4C:33:70:A1:8C` |
| `lineage.bin` | | | Proof-of-rotation lineage `ci` → `feed-release` (made with `apksigner rotate --set-rollback false`). | |

## Why

`ci.p12` and its password are committed, so anyone could sign an APK Android would accept as a
Enhanced Feed update. Replacing it outright would force an uninstall (and lose settings), so it is rotated.

## How CI signs (`.github/workflows/build.yml`)

1. Gradle signs the release APK with `ci.p12` (v2; minSdk is 31, so no v1).
2. "Rotate signing key (v3 lineage)" checks that `signing/lineage.bin` runs `ci` → `feed-release`,
   then re-signs with `apksigner sign <ci> --next-signer <feed-release> --lineage signing/lineage.bin
   --rotation-min-sdk-version 28`. Result: v2 signed by `ci`, v3 signed by `feed-release` carrying
   the lineage.
3. The build fails unless `apksigner verify --print-certs` shows the v3 signer is `feed-release`,
   the v2 signer (API 26-27 pass) is `ci`, and `apksigner lineage` on the APK starts at `ci`
   (rollback disabled) and hands over to `feed-release`. Both SHA-256s go in the job summary.

The installed build (signed with `ci` only) accepts the first rotated build because the lineage
proves `ci` handed over. From then on the phone trusts `feed-release`, and since `ci` lost the
rollback capability, **an APK signed only with `ci.p12` can no longer update Enhanced Feed**.

## Where the secret lives

- `feed-release.p12` is committed; it is a PKCS12 keystore encrypted with AES-256-CBC (PBES2,
  PBKDF2-HMAC-SHA256), useless without its password.
- The password is the GitHub Actions secret `FEED_KEY_PASSWORD`, and is also kept in the owner's password
  vault. Never put it in the repo, a log or a command line literal (the workflow passes it with
  `--ks-pass env:...`).
- Losing the password means losing the ability to ship updates that install in place. Keep the
  vault copy.

## Builds without the secret

Pull requests from forks don't get repository secrets. Those builds skip rotation and warn: the APK
is signed with `ci.p12` only and will **not** install over a rotated Enhanced Feed. That is expected.

## Launcher whitelists (`FeedBridge`)

Lawnchair's and Origami's `FeedBridge` match `Signature.hashCode()` against
`signingInfo.signingCertificateHistory` (Android 9+), which includes the retired `ci.p12`
certificate (`0xa5fc8e14`), so the existing whitelist entry keeps matching rotated builds. But that
key is public, so a launcher should trust the **new** certificate instead, ideally with
`PackageManager.hasSigningCertificate("dev.dawnofwar911.enhancedfeed", <SHA-256 bytes of feed-release>, CERT_INPUT_SHA256)`
(follows the lineage). If it keeps the hash-code scheme, the `feed-release` certificate's
`Signature.hashCode()` is **`0x25353b74`** (computed as in docs/PLAN.md).

## Rotating again

Extend the committed lineage (`apksigner rotate --in signing/lineage.bin --old-signer <feed-release>
--new-signer <next key> --out lineage2.bin`) and keep signing with every key in order
(`--next-signer` for each). Never start a fresh lineage from `ci.p12`.

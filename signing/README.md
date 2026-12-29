# CI signing key

`ci.p12` is a PKCS12 keystore (alias `feed`, store and key password `enhancedfeed`) used to sign every CI build,
so each new APK installs over the previous one.

It is committed on purpose, the same way as Origami's CI key: the app is sideloaded for personal use and this key only
proves "updates come from the same build pipeline". To keep a private key instead, add repository secrets `KEYSTORE`
(base64 keystore), `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`; the workflow uses them when present. Switching
keys means uninstalling the old build once.

Launcher whitelists (Lawnchair/Origami `FeedBridge`) identify this key by `Signature.hashCode()` =
`0xa5fc8e14`; see docs/PLAN.md for how it is computed. A different key means a different hash.

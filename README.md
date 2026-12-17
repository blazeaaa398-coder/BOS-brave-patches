# BOS Brave Patches

Brave Browser (`com.brave.browser`) Morphe patches, trimmed to Brave only.

- Fork: https://github.com/blazeaaa398-coder/BOS-brave-patches
- Upstream: https://github.com/heval99/Heval-Morphe-Patches (v3.4.0, main `c99ab2b730e3`)
- Supported Brave: **1.101.63** (APKM, experimental target). No Brave Nightly/Beta target.
- Add to Morphe Manager: https://morphe.software/add-source?github=blazeaaa398-coder/BOS-brave-patches

## Removed in this fork (see BOS-AUDIT.md)

- **Brave Origin** (+ its Resource Defaults) — faked a subscription and turned the
  analytics / statistics-reporting / web-discovery switches ON by default.
- **Userscripts** (+ the whole `extensions/bravemonkey` extension) — downloaded and
  executed arbitrary JavaScript on visited pages.
- **DNS filter** — forced a third-party DNS-over-HTTPS resolver (default
  CleanBrowsing Family) and locked the Secure DNS setting via enterprise policy.
- Every non-Brave app from upstream (452 patches / ~116 apps upstream; 16 Brave
  patches here, all opt-in / default off).

Not device-tested. Unsigned by the upstream key.

# BOS Brave Patches

Brave Browser (`com.brave.browser`) Morphe patches, trimmed to Brave only.

- Fork: https://github.com/blazeaaa398-coder/BOS-brave-patches
- Upstream: https://github.com/heval99/Heval-Morphe-Patches (v3.4.0, main `c99ab2b730e3`)
- Supported Brave: **1.101.68 / 1.101.67** (also 1.101.66 and 1.101.63 for rollback; APKM, experimental targets). No Brave Nightly/Beta target.
- Add to Morphe Manager: https://morphe.software/add-source?github=blazeaaa398-coder/BOS-brave-patches

## Removed in this fork (see BOS-AUDIT.md)

- **Brave Origin** (+ its Resource Defaults) — faked a subscription and turned the
  analytics / statistics-reporting / web-discovery switches ON by default.
- **Userscripts** (+ the whole `extensions/bravemonkey` extension) — downloaded and
  executed arbitrary JavaScript on visited pages.
- **DNS filter** — forced a third-party DNS-over-HTTPS resolver (default
  CleanBrowsing Family) and locked the Secure DNS setting via enterprise policy.
- Every non-Brave app from upstream (452 patches / ~116 apps upstream; 19 Brave
  patches here; Disable ads, Disable telemetry, Strip tracking
  parameters, Dark launcher icon, Dynamic site-coloured bars and
  Floating round search pill default on, the other 13 opt-in).

Not device-tested. Unsigned by the upstream key.

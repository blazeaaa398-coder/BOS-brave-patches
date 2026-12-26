package app.template.patches.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

// BOS fork: trimmed to Brave only. Values copied verbatim from upstream
// heval99/Heval-Morphe-Patches v3.4.0 (main c99ab2b730e3), where the same
// definitions carried long verification notes for Brave 1.101.63
// (versionCode 430106304, GitHub release Bravearm64Universal.apk).
// No Brave Nightly / Beta target: upstream covers stable com.brave.browser only.
//
// BOS v3.4.6 (2026-12-26): targets extended to Brave 1.101.66 / 1.101.67 /
// 1.101.68 with no patch-code or fingerprint changes. Upstream verified
// 1.101.66 (2026-12-18) and 1.101.67 (2026-12-19) with no code changes:
// all Brave smoke tests pass, FingerprintProbe OK-unique (known double
// PlainTextShareFingerprint match aside), CLI without -f applies every
// Brave patch. For 1.101.68 (upstream dev, 2026-12-25/26) the dex files
// differ from 1.101.67 only in checksums, version strings and the
// versionCode constant, so the same fingerprints hold; upstream smoke/CLI
// on 1.101.68 were not run when that note was written. 1.101.63 stays
// listed for rollback. All targets remain experimental.
object Constants {
    val COMPATIBILITY_BRAVE = Compatibility(
        name = "Brave Browser",
        packageName = "com.brave.browser",
        apkFileType = ApkFileType.APKM,
        appIconColor = 0xFF4500,
        signatures = setOf("9c2db70513515fdbfbbc585b3edf3d7123d4dc67c94ffd306361c1d79bbf18ac"),
        targets = listOf(
            AppTarget(version = "1.101.63"),
            AppTarget(version = "1.101.66"),
            AppTarget(version = "1.101.67"),
            AppTarget(version = "1.101.68"),
        )
    )

    // Same app, used by the experimental Brave patches so Morphe Manager flags
    // them as experimental. All patches kept in this BOS fork use this entry.
    val COMPATIBILITY_BRAVE_EXPERIMENTAL = Compatibility(
        name = "Brave Browser",
        packageName = "com.brave.browser",
        apkFileType = ApkFileType.APKM,
        appIconColor = 0xFF4500,
        signatures = setOf("9c2db70513515fdbfbbc585b3edf3d7123d4dc67c94ffd306361c1d79bbf18ac"),
        targets = listOf(
            AppTarget(version = "1.101.63", isExperimental = true),
            AppTarget(version = "1.101.66", isExperimental = true),
            AppTarget(version = "1.101.67", isExperimental = true),
            AppTarget(version = "1.101.68", isExperimental = true),
        )
    )
}

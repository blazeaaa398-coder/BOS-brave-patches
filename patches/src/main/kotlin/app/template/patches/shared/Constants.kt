package app.template.patches.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

// BOS fork: trimmed to Brave only. Values copied verbatim from upstream
// heval99/Heval-Morphe-Patches v3.4.0 (main c99ab2b730e3), where the same
// definitions carried long verification notes for Brave 1.101.63
// (versionCode 430106304, GitHub release Bravearm64Universal.apk).
// No Brave Nightly / Beta target: upstream covers stable com.brave.browser only.
object Constants {
    val COMPATIBILITY_BRAVE = Compatibility(
        name = "Brave Browser",
        packageName = "com.brave.browser",
        apkFileType = ApkFileType.APKM,
        appIconColor = 0xFF4500,
        signatures = setOf("9c2db70513515fdbfbbc585b3edf3d7123d4dc67c94ffd306361c1d79bbf18ac"),
        targets = listOf(
            AppTarget(version = "1.101.63"),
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
            AppTarget(
                version = "1.101.63",
                isExperimental = true,
            ),
        )
    )
}

package app.template.patches.brave.ui

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.resourcePatch
import app.template.patches.shared.Constants.COMPATIBILITY_BRAVE_EXPERIMENTAL
import org.w3c.dom.Element
import java.io.File

private const val NIGHT_BACKGROUND = "bos_brave_icon_background_night"

/**
 * Dark launcher icon in night mode: the orange lion on a black-grey background
 * (#262626, like the Phone/Telegram dock icons) instead of white.
 *
 * Brave's default icon is an adaptive icon (ic_launcher / app_icon, plus the
 * round variant): a lion foreground layer over a light background. This patch
 * adds a night-qualified copy of that adaptive icon with only the background
 * swapped for the dark colour; the foreground (the lion, white face included)
 * and the monochrome layer are referenced unchanged. The day icon is not
 * touched. Whether the launcher picks the night variant up and redraws the
 * dock on a theme change depends on the launcher (ColorOS included) and can
 * only be checked on the device.
 *
 * Flat-artwork icon variants (transparent foreground, artwork as background)
 * are skipped: their white is baked into the artwork and cannot be recoloured
 * by swapping the background layer.
 */
@Suppress("unused")
val darkLauncherIconPatch = resourcePatch(
    name = "Dark launcher icon",
    description = "In night mode the launcher icon is the orange lion on a dark background instead of white.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BRAVE_EXPERIMENTAL)

    execute {
        // Patcher decodes resources on request: decode what is read below.
        decode("res/mipmap*", "res/drawable*", "res/values/colors.xml")
        val res = this["res"]

        val names = listOf("ic_launcher", "ic_launcher_round", "app_icon", "app_icon_round")
        val icons = res.listFiles().orEmpty()
            .filter { it.isDirectory && (it.name.startsWith("mipmap") || it.name.startsWith("drawable")) }
            .filter { !it.name.contains("-night") }
            .flatMap { dir -> names.map { File(dir, "$it.xml") } }
            .filter { it.isFile && it.readText().contains("<adaptive-icon") }
        if (icons.isEmpty()) throw PatchException("no adaptive launcher icon (ic_launcher/app_icon) found")

        // The dark background colour, as a resource: some launchers show the
        // default icon for a colour written straight into the layer.
        document("res/values/colors.xml").use { xml ->
            val existing = xml.getElementsByTagName("color")
            val present = (0 until existing.length)
                .any { (existing.item(it) as Element).getAttribute("name") == NIGHT_BACKGROUND }
            if (!present) {
                val colour = xml.createElement("color")
                colour.setAttribute("name", NIGHT_BACKGROUND)
                colour.textContent = "#ff262626"
                xml.documentElement.appendChild(colour)
            }
        }

        var written = 0
        for (icon in icons) {
            var foreground: Element? = null
            var monochrome: Element? = null
            document("res/${icon.parentFile.name}/${icon.name}").use { xml ->
                foreground = xml.getElementsByTagName("foreground").item(0) as? Element
                monochrome = xml.getElementsByTagName("monochrome").item(0) as? Element
            }
            val fg = foreground ?: continue
            val fgDrawable = fg.getAttribute("android:drawable")
            // Flat artwork: nothing above the background, white baked in. Skip.
            if (fgDrawable.isEmpty() || fgDrawable.contains("transparent")) continue

            fun layer(tag: String, element: Element): String {
                val attrs = element.attributes
                val rendered = (0 until attrs.length).joinToString(" ") { index ->
                    val attr = attrs.item(index)
                    "${attr.nodeName}=\"${attr.nodeValue}\""
                }
                return "    <$tag $rendered />"
            }

            val nightIcon = buildString {
                appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
                appendLine("<adaptive-icon xmlns:android=\"http://schemas.android.com/apk/res/android\">")
                appendLine("    <background android:drawable=\"@color/$NIGHT_BACKGROUND\" />")
                appendLine(layer("foreground", fg))
                monochrome?.let { appendLine(layer("monochrome", it)) }
                appendLine("</adaptive-icon>")
            }

            // Night qualifier goes before density/version: mipmap-anydpi-v26
            // becomes mipmap-night-anydpi-v26, drawable becomes drawable-night.
            val parts = icon.parentFile.name.split("-").toMutableList()
            parts.add(1, "night")
            val nightDir = parts.joinToString("-")
            resourceFile("res/$nightDir/${icon.name}").apply {
                parentFile.mkdirs()
                writeText(nightIcon)
            }
            written++
        }
        if (written == 0) throw PatchException(
            "launcher icon has no lion foreground layer to keep (flat artwork only)",
        )
    }
}

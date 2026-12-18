package app.template.patches.brave.toolbar

import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.template.patches.brave.userscripts.ApplicationOnCreateFingerprint
import app.template.patches.shared.Constants.COMPATIBILITY_BRAVE_EXPERIMENTAL
import app.template.patches.shared.addInstructionsAtControlFlowLabelChecked
import com.android.tools.smali.dexlib2.Opcode

private const val GLASS = "Lapp/template/extension/brave/GlassToolbar;"

/**
 * BOS: matte glass bottom bar (Telegram-bar style) + round pill address/search field like Chrome.
 * Local rendering only, fail-open in the extension; no network, trackers or data collection.
 * The bar stays in place (not floating) so Chromium toolbar layout, touch zones and
 * hide-on-scroll are untouched. True backdrop refraction is not promised.
 */
@Suppress("unused")
val glassBottomBarPatch = bytecodePatch(
    name = "Glass bottom bar",
    description = "Matte translucent glass bottom toolbar with a round pill address bar, like Chrome. Local rendering only.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BRAVE_EXPERIMENTAL)

    extendWith("extensions/brave.mpe")

    execute {
        val onCreate = ApplicationOnCreateFingerprint.method
        val returns = onCreate.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_VOID }
            .map { it.index }
        if (returns.isEmpty()) throw PatchException("${onCreate.name}: no return-void")
        // Install after super.onCreate() has run: hook every return of Application.onCreate.
        // p0 is the Application itself; the extension only registers lifecycle callbacks and
        // restyles toolbar views when an activity resumes. It never throws.
        returns.asReversed().forEach { index ->
            onCreate.addInstructionsAtControlFlowLabelChecked(
                index,
                "invoke-static/range {p0 .. p0}, $GLASS->install(Landroid/content/Context;)V",
            )
        }
    }
}

package app.template.patches.brave.ui

import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.template.patches.shared.Constants.COMPATIBILITY_BRAVE_EXPERIMENTAL
import app.template.patches.shared.addInstructionsAtControlFlowLabelChecked
import com.android.tools.smali.dexlib2.Opcode

private const val BARS_FADE = "Lapp/template/extension/brave/BarsFade;"

// Bos 2026-12-26: remove the bottom bar shell completely, only a round
// floating address pill. Checked in the official Brave 1.101.68 APK
// first: there is no native Chrome two-row bottom shell to switch on.
// Chrome's bottom omnibox (BottomOmnibox + AddressBarPreference) is
// already the row Bos uses, and Brave's second-row bottom toolbar is
// mutually exclusive with it by code -- its enabled check returns
// false when the omnibox is at the bottom and the bottom container
// slot is hidden when that toolbar is on -- so both rows together are
// not a flag or a default. This patch therefore does the maximum:
// shell transparent/removed, pill fully round with side/bottom
// margins, stock pill shade and tab/menu icons untouched, dynamic
// site colour of the top bar kept by the Dynamic site-coloured bars
// patch. Chromium reserves the bottom strip for the controls, so the
// page itself does not draw around the pill; that strip shows the
// window colour. Keyboard, insets and rotation are the risk areas.
// Not device-tested.
@Suppress("unused")
val floatingPillPatch = bytecodePatch(
    name = "Floating round search pill",
    description = "Removes the bottom bar shell completely: no solid bar background " +
        "to the edges and no strip below. Only the address pill floats, fully round " +
        "with margins on the sides and below, in its stock shade; tab and menu " +
        "buttons stay stock. The page does not draw into the reserved bottom strip, " +
        "so around the pill is the window colour. No native Chrome two-row bottom " +
        "shell exists in Brave to switch on instead.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BRAVE_EXPERIMENTAL)

    extendWith("extensions/brave.mpe")

    execute {
        val onResume = TabbedActivityOnResumeFingerprint.method
        val returns = onResume.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_VOID }
        if (returns.isEmpty()) throw PatchException("${onResume.name}: no return-void")
        // p0 is this; invoke-static/range fits any register number.
        // Idempotent in the extension; floating mode wins over the
        // bottom strip sync of the Dynamic site-coloured bars patch.
        onResume.addInstructionsAtControlFlowLabelChecked(
            returns.last().index,
            "invoke-static/range {p0 .. p0}, $BARS_FADE->installFloating(Landroid/app/Activity;)V",
        )
    }
}

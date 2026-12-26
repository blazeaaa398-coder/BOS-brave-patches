package app.template.patches.brave.ui

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.template.patches.shared.Constants.COMPATIBILITY_BRAVE_EXPERIMENTAL
import app.template.patches.shared.addInstructionsAtControlFlowLabelChecked
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val TAB = "Lorg/chromium/chrome/browser/tab/Tab;"
private const val CONTEXT = "Landroid/content/Context;"

// Chromium's TopUiThemeColorProvider.isThemingAllowed(Tab)Z (t0l.q in Brave 1.101.68):
//   return tab.isThemingAllowed() && (allowThemingOnTablets || !isTablet)
//       && !(!allowThemingInNightMode && ColorUtils.inNightMode(tab.getContext()))
//       && !tab.isNativePage() && !tab.isIncognito();
// The Tab interface name and its isNativePage/isIncognito names are kept by R8; the
// inNightMode helper is the only invoke-static (Context)Z in the method and the
// getContext call is the only ()Context call on Tab. That shape is unique in
// Brave 1.101.68 (checked against the official Bravearm64Universal.apk dex).
//
// Why the bars went black: Chromium does not apply a site's theme-color at all in
// night mode (allowThemingInNightMode is false for the tabbed activity), so the
// status bar, top toolbar and bottom search/menu bar fall back to the default
// dark surface colour -- which the AMOLED patch then remaps to pure black. In
// light mode (or Brave Dark with the system light) the same sites coloured both
// bars dynamically, per site, from their theme-color. There is no Brave setting
// for this: Settings > Appearance > Dynamic colors is the system palette, not
// the site colour.
internal object ThemingAllowedFingerprint : Fingerprint(
    returnType = "Z",
    parameters = listOf(TAB),
    filters = listOf(
        methodCall(definingClass = TAB, name = "isNativePage"),
        methodCall(definingClass = TAB, name = "isIncognito"),
    ),
    custom = { method, _ ->
        val refs = method.implementation?.instructions?.toList().orEmpty()
            .mapNotNull { (it as? ReferenceInstruction)?.let { insn -> insn.opcode to insn.reference } }
        refs.any { (opcode, ref) ->
            opcode == Opcode.INVOKE_STATIC && ref is MethodReference && ref.returnType == "Z" &&
                ref.parameterTypes.map(CharSequence::toString) == listOf(CONTEXT)
        } && refs.any { (_, ref) ->
            ref is MethodReference && ref.definingClass == TAB && ref.returnType == CONTEXT &&
                ref.parameterTypes.isEmpty()
        }
    },
)

@Suppress("unused")
val dynamicSiteColouredBarsPatch = bytecodePatch(
    name = "Dynamic site-coloured bars",
    description = "Status bar, top bar and bottom search/menu bar follow each site's " +
        "theme colour, also in dark mode and with AMOLED black theme. No setting in Brave.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BRAVE_EXPERIMENTAL)

    execute {
        // Force the inNightMode(tab.getContext()) result to false, so night mode no
        // longer disallows site theming. Everything else stays stock: incognito and
        // native pages still use the default colour, the too-bright theme-colour
        // guard still applies, and the icon tint / status-bar icon contrast are
        // still chosen by Chromium from the site colour. AMOLED keeps remapping
        // the dark interior surfaces to black; it no longer decides the bars.
        val method = ThemingAllowedFingerprint.method
        val instructions = method.instructions.toList()
        val nightCalls = instructions.withIndex().filter { (_, insn) ->
            val ref = (insn as? ReferenceInstruction)?.reference
            insn.opcode == Opcode.INVOKE_STATIC && ref is MethodReference && ref.returnType == "Z" &&
                ref.parameterTypes.map(CharSequence::toString) == listOf(CONTEXT)
        }
        if (nightCalls.size != 1) {
            throw PatchException(
                "${method.definingClass}->${method.name}: expected one inNightMode(Context)Z call, " +
                    "found ${nightCalls.size}",
            )
        }
        val moveResultIndex = nightCalls.single().index + 1
        val moveResult = instructions.getOrNull(moveResultIndex)
            ?: throw PatchException("${method.name}: no instruction after the inNightMode call")
        if (moveResult.opcode != Opcode.MOVE_RESULT) {
            throw PatchException("${method.name}: expected move-result after inNightMode, got ${moveResult.opcode}")
        }
        val register = (moveResult as OneRegisterInstruction).registerA
        if (register > 255) throw PatchException("${method.name}: result register v$register does not fit const/16")
        // Insert before the instruction after move-result, moving its labels onto the
        // inserted const so a branch to that instruction runs the forcing too.
        method.addInstructionsAtControlFlowLabelChecked(
            moveResultIndex + 1,
            "const/16 v$register, 0x0",
        )
    }
}

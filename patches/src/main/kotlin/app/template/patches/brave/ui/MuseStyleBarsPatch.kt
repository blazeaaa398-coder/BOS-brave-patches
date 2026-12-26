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
private const val BARS_FADE = "Lapp/template/extension/brave/BarsFade;"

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
// light mode the same sites coloured both bars dynamically, per site, from
// their theme-color. There is no Brave setting for this.
//
// History: dynamic bars shipped in BOS 1.0.50, were replaced by a Muse-style
// fade in 1.0.51-1.0.58 (changed nothing on device, removed in 1.0.59, bars
// without site colour), and Bos asked on 2026-12-26 to bring Dynamic Color
// back: better than a constant black bar on top. This restores the exact
// 1.0.50 mechanism and keeps the bottom strip sync Bos approved in 1.0.55.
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

// ChromeTabbedActivity.onResume()V -- class and override name are kept.
internal object TabbedActivityOnResumeFingerprint : Fingerprint(
    definingClass = "Lorg/chromium/chrome/browser/ChromeTabbedActivity;",
    name = "onResume",
    returnType = "V",
    parameters = emptyList(),
)

@Suppress("unused")
val museStyleBarsPatch = bytecodePatch(
    name = "Dynamic site-coloured bars",
    description = "Status bar, top bar and bottom search/menu bar follow each site's " +
        "theme colour, also in dark mode and with AMOLED black theme, instead of a " +
        "constant black top bar. Search pill stock, strip below in the colour " +
        "around the pill; pill and tab button shifted right towards the " +
        "three-dot menu, which stays at the right edge. No setting in Brave.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BRAVE_EXPERIMENTAL)

    extendWith("extensions/brave.mpe")

    execute {
        // 1. Dynamic site colour, exactly as BOS 1.0.50: force the
        //    inNightMode(tab.getContext()) result to false, so night mode no
        //    longer disallows site theming. Everything else stays stock:
        //    incognito and native pages still use the default colour, the
        //    too-bright theme-colour guard still applies, and the icon tint /
        //    status-bar icon contrast are still chosen by Chromium from the
        //    site colour. AMOLED keeps remapping the dark interior surfaces
        //    to black; it no longer decides the bars. No colour is hardcoded.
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

        // 2. Bottom strip sync on every resume (idempotent in the extension),
        //    unchanged from BOS 1.0.55/1.0.59: no dark strip under the search
        //    bar, search pill stock, only the strip below the bar takes the
        //    colour around the address pill to the end of the screen, divider
        //    transparent. With dynamic bars that colour now follows the site.
        val onResume = TabbedActivityOnResumeFingerprint.method
        val returns = onResume.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_VOID }
        if (returns.isEmpty()) throw PatchException("${onResume.name}: no return-void")
        // p0 is this; invoke-static/range fits any register number.
        onResume.addInstructionsAtControlFlowLabelChecked(
            returns.last().index,
            "invoke-static/range {p0 .. p0}, $BARS_FADE->install(Landroid/app/Activity;)V",
        )
    }
}

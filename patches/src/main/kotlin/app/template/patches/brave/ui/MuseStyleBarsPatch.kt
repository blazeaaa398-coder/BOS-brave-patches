package app.template.patches.brave.ui

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.template.patches.shared.Constants.COMPATIBILITY_BRAVE_EXPERIMENTAL
import app.template.patches.shared.addInstructionsAtControlFlowLabelChecked
import app.template.patches.shared.addInstructionsChecked
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val TAB = "Lorg/chromium/chrome/browser/tab/Tab;"
private const val CONTEXT = "Landroid/content/Context;"
private const val BARS_FADE = "Lapp/template/extension/brave/BarsFade;"

// Chromium's TopUiThemeColorProvider.isThemingAllowed(Tab)Z (t0l.q in Brave 1.101.68):
// the Tab interface name and its isNativePage/isIncognito names are kept by R8; the
// inNightMode helper is the only invoke-static (Context)Z in the method and the
// getContext call is the only ()Context call on Tab. That shape is unique in
// Brave 1.101.68 (checked against the official Bravearm64Universal.apk dex).
//
// Бос verdict on 1.0.50 (dynamic site-coloured bars): it worked where a site
// gives a theme-color (APKMirror orange top and bottom) and stayed a black
// strip where it does not. His call: no site adaptation for any site --
// instead a Muse-style fade for all sites: gradient into black upward in
// dark mode, into white upward in light mode, and no separating line
// between the bottom edge and the search bar.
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
    name = "Bars without site colour",
    description = "Bars never take a site's colour: the status bar and the bottom " +
        "search/menu bar keep Brave's own default colour on every site. " +
        "No bottom strip: the search pill stays stock and only the strip " +
        "below the bar takes the colour around the address pill, to the end of the screen. No setting in Brave.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_BRAVE_EXPERIMENTAL)

    extendWith("extensions/brave.mpe")

    execute {
        // 1. Site theming off for every site: isThemingAllowed always false, so
        //    status bar, top bar and bottom search/menu bar keep Brave's own
        //    default colour (pure black with AMOLED) on APKMirror too.
        val theming = ThemingAllowedFingerprint.method
        theming.addInstructionsChecked(
            0,
            """
                const/4 v0, 0x0
                return v0
            """,
        )

        // 2. Bottom strip sync on every resume (idempotent in the
        //    extension). The top fade overlay from BOS 1.0.51-1.0.58 was
        //    removed in v3.4.19: it changed nothing on Bos's device.
        //    Chromium paints the status-bar zone itself
        //    (EdgeToEdgeBaseLayout.onDraw, theme colour) and pads the
        //    content below it in two places; its own top edge-to-edge
        //    is behind the EdgeToEdgeTopInset feature (default off in
        //    Brave) and page opt-in, so a transparent status bar with
        //    the page showing through is not achievable by this patch.
        //    Bottom (Bos on 1.0.52): no dark strip under the search bar.
        //    The strip was Android's navigation-bar contrast scrim
        //    darkening the bar colour; the extension turns contrast
        //    enforcement off, keeps the navigation colour synced to the
        //    bottom toolbar colour and fills the gesture inset with that
        //    same colour to the edge of the screen, divider transparent.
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

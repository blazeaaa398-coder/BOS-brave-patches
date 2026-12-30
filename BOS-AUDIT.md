# BOS audit — Brave patches (2026-12-17)

Upstream: heval99/Heval-Morphe-Patches, stable **v3.4.0**, main `c99ab2b730e3034239278861e45faa97fb39b99a`.
Newer source checked: `dev` prerelease v3.5.0-dev.6 (2026-12-17) — same Brave
1.101.63 target, adds one opt-in "Fullscreen mode" patch and reworks the toolbar
hook; not taken (prerelease, no newer Brave version). Brave Nightly: upstream has
no Nightly/Beta target at all (stable `com.brave.browser` only), so nothing to
take cleanly for Nightly from this source.

Upstream bundle: 452 patches, ~116 apps. Brave: 19 patches, all for Brave
**1.101.63** (APKM). This fork is trimmed to Brave only: 16 patches, all
`default = false` (opt-in), all on the experimental target.

## Cut

1. **Brave Origin** (`brave/BraveOriginPatch.kt`, was `default = true`) — fakes a
   subscription: forces subscription-active / valid-token / credential-summary
   checks true. Its bundled **Resource Defaults** resource patch sets
   `defaultValue="true"` on all nine Origin switches, including
   `privacy_preserving_analytics_switch`, `statistics_reporting_switch` and
   `web_discovery_project_switch` — i.e. analytics, usage ping and web discovery
   ON by default, wired to the native prefs `brave.p3a.enabled`,
   `brave.stats.reporting_enabled`, `brave.web_discovery_enabled`. Cut whole file.
2. **Userscripts** (`brave/userscripts/UserscriptsPatch.kt` + whole
   `extensions/bravemonkey/`) — a full userscript manager: downloads scripts over
   HTTPS (`MonkeyStore`, HttpURLConnection, incl. update/download URLs and
   GreasyFork-style site support), stores them, and injects/executes arbitrary
   JavaScript in visited pages via `javascript:` tab loads; adds an exported
   install activity answering `bravemonkey-install://` links. Cut patch +
   extension. Kept `brave/userscripts/Fingerprints.kt` (plain fingerprints only,
   no patch) because "Force copy and paste" / "Force picture-in-picture" and
   "Strip menu and settings bloat" reuse its page-load / menu-builder anchors.
3. **DNS filter** (`brave/misc/dns/`) — injects Chromium enterprise policies
   `DnsOverHttpsMode` + `DnsOverHttpsTemplates` into every policy bundle,
   forcing all DNS through a patch-time resolver (default CleanBrowsing Family,
   strict mode = no fallback) and locking the Secure DNS setting ("managed by
   an organisation"). Bos already runs NextDNS; a forced third-party resolver is
   unwanted. Cut. (Shared `shared/misc/dns` helper not kept either.)
4. **All non-Brave apps** — every other app folder under `patches/.../patches/`,
   every other extension (incl. `gmscore`, `signature`, `hevalcontrols`,
   `webviewads`), shared helpers Brave does not use (incl. GmsCore support and
   signature-spoofing code under `shared/misc/`), upstream workflows, smoke
   tests, docs/assets. `shared/Constants.kt` reduced to the two Brave
   compatibility entries (values verbatim from upstream).

## Kept patches (16, all opt-in)

AMOLED black theme; Block motion sensors; Bookmark speed dial; Disable ads;
Disable telemetry; Force copy and paste; Force max refresh rate; Force
picture-in-picture; Hide promotional prompts; Keep toolbar visible; Preserve
last active tab; Stop background sync wakeups; Stop promo notifications; Strip
menu and settings bloat; Strip tracking parameters; Turn off Brave News.

## Audit of what remains

- **Network:** no network code in the kept patches or in `extensions/brave`
  (no HttpURLConnection/OkHttp/Socket/URL loading; only `java.net.URI` parsing
  in UrlStripper). No update checker, no analytics endpoint, no remote config.
- **Analytics defaults:** nothing turns analytics on. "Disable telemetry" does
  the opposite: forces `brave.p3a.enabled` and `brave.stats.reporting_enabled`
  off on every start, pins crash-upload consent false, and nulls the install
  referrer promo code. All kept patches are default-off in Morphe Manager.
- **Script execution:** only the two built-in, fixed page scripts (Force copy
  and paste / Force picture-in-picture, `extensions/brave/PageScripts.java`) —
  constant strings, no download, no user script, read/send nothing; they run
  in the page main world on http(s) pages (incl. private tabs) only when the
  user enables those patches. No arbitrary/userscript execution remains.
- **DNS:** no DNS/DoH change remains; Brave Secure DNS stays user-controlled.
- **Spoofing:** no signature spoofing, no GmsCore, no device/identity spoofing,
  no subscription/premium fake remains. Block motion sensors reports no sensor
  to websites (privacy, opt-in).
- **Native payloads:** none — no .so/.jar/.aar/.dex in kept tree (only the
  Gradle wrapper jar); no `loadLibrary`/`System.load`, no DexClassLoader, no
  `addJavascriptInterface`. Extension is pure Java (`extensions/brave.mpe`).
- **Reflection:** extension uses reflection/Class.forName only to call Brave's
  own renamed Tab/bookmark methods (TabBridge/SpeedDial); no code loading.

## Caveats

- Brave 1.101.63 only, experimental target; fingerprints are string/shape
  based and may break on the next Brave release.
- Built via GitHub Actions; not device-tested by BOS. Upstream claims smoke
  tests + CLI apply on 1.101.63 (see upstream Constants notes); runtime was
  only partially checked upstream (emulator, x86_64).
- Unsigned by the upstream key; Morphe Manager may show a different signer.

Privacy defaults pass (2026-12-17, v3.4.2): Disable ads and Disable telemetry now
default ON (were opt-in); other 14 patches stay opt-in. Brave Origin, Userscripts
and DNS filter verified still removed (only Fingerprints.kt remains under
brave/userscripts/ for page-load/menu anchors; no bravemonkey extension, no
DnsOverHttps policy code).

## 2026-12-18 tracker defaults
- Strip tracking parameters is now default=true (was opt-in): tracking parameters are removed from copied/shared links by default. Local URL cleaning only, no network/trackers added. Disable telemetry already default=true.

## 2026-12-18 glass bottom bar (v3.4.4)
- New patch "Glass bottom bar", default ON: matte translucent bottom toolbar
  (Telegram-bar style, in place, not floating) + round pill address/search
  field like Chrome. Extension `GlassToolbar.java`: lifecycle callbacks +
  view background drawables only. No network, clipboard, identifiers,
  permissions or data collection; fail-open if Brave view ids change.
  No true backdrop refraction (toolbar is not a sampled window).
- Disable telemetry, Disable ads and Strip tracking parameters remain
  default ON. Brave 1.101.63 only; not device-tested.

## 2026-12-18 glass rollback (v3.4.5)
- Bos device verdict: glass bottom bar design did not work (bar stayed
  white / search bar looked wrong), asked to return Brave exactly as
  before and check trackers/unneeded stuff is still removed.
- Removed: "Glass bottom bar" patch, round pill address bar and
  extension GlassToolbar.java. Back to the 16-patch v3.4.3 set.
- Audit before release (code tree scan): no network code in kept
  patches/extension (no HttpURLConnection/OkHttp/Socket/URL loading),
  no analytics endpoint, update checker or remote config; no
  DnsOverHttps policy, no Brave Origin / Userscripts, no signature
  spoofing/GmsCore, no native payloads, loadLibrary, DexClassLoader or
  addJavascriptInterface. Disable telemetry (brave.p3a.enabled and
  brave.stats.reporting_enabled forced off, crash-upload consent
  pinned false), Disable ads and Strip tracking parameters remain
  default ON. No new domains, permissions or data collection.
  Brave 1.101.63 stable only; not device-tested.

## 2026-12-26 Brave 1.101.67 / 1.101.68 targets (v3.4.6)

- Diff-only audit, as ordered. Upstream heval99/Heval-Morphe-Patches:
  stable v3.6.0 (2026-12-20, Brave 1.101.66), dev v4.0.0-dev.8
  (2026-12-26, Brave 1.101.68). Brave target history upstream:
  1.101.63 -> 1.101.66 (2026-12-18, commit 795a3ecd) -> 1.101.67
  (2026-12-19) -> 1.101.68 (2026-12-25/26, commit de1c8d3c).
- No patch-code or fingerprint change was needed or made. Upstream
  notes (docs/app-notes/brave.md): 1.101.66 and 1.101.67 needed no code
  changes, all Brave smoke tests pass, FingerprintProbe OK-unique
  except the known double PlainTextShareFingerprint match, CLI without
  -f applies every Brave patch. For 1.101.68 the dex files differ from
  1.101.67 only in checksums, version strings and the versionCode
  constant (same signer, versionCode 430106804), so the same
  fingerprints hold; upstream smoke/CLI/runtime on 1.101.68 were not
  run when that note was written. This fork was not device-tested and
  no Brave APK was patched locally for this release.
- Targets now: 1.101.68 and 1.101.67, plus 1.101.66 and 1.101.63 kept
  for rollback, all experimental APKM, same signature. Patch set
  unchanged: the same 16 patches, Disable ads / Disable telemetry /
  Strip tracking parameters default ON, other 13 off, no glass bar.
- Upstream Brave changes since v3.4.0 NOT taken (scope unchanged):
  Fullscreen mode, Allow incognito screenshots, Four-column new tab
  tiles, Custom new tab wallpaper, Auto-hide toolbar with
  accessibility services (upstream default ON), External download
  manager, Scroll with volume keys; Brave Origin (default ON
  upstream), Userscripts and DNS filter stay cut. The only upstream
  edits touching kept patches were the Keep toolbar visible refactor
  for Fullscreen mode and Strip tracking parameters moving to a shared
  clean-links extension; neither is needed for 1.101.67/1.101.68 and
  neither was ported.
- Tracker/data verdict for this diff: clean. Only target versions,
  version strings and docs changed in this fork; no new network hosts,
  permissions, identifiers, clipboard/input access or analytics code,
  and nothing that collects data was added.

## 2026-12-26 Dark launcher icon + AMOLED fix (v3.4.7)

- New patch **Dark launcher icon** (default ON, 17 patches now): adds a
  night-qualified copy of Brave's adaptive launcher icon
  (ic_launcher/app_icon + round) with only the background swapped to
  #262626 (black-grey like the Phone/Telegram dock icons); the lion
  foreground and monochrome layer are referenced unchanged, the day icon
  is untouched. Flat-artwork icon variants (transparent foreground) are
  skipped. Whether the ColorOS launcher loads the night variant and
  redraws the dock on a theme change is device-only; not device-tested.
- **AMOLED black theme fix**: there is no AMOLED setting in Brave by
  design, the patch applies automatically -- but it was gated on the
  system night mode (Context uiMode), so with Brave's own Appearance set
  to Dark while the system is light it silently did nothing. The gate is
  removed; remapDark only touches opaque dark grey surface shades
  (widened: max <= 0x2F/spread <= 20 to black, max <= 0x45/spread <= 22
  to near black). Description now says there is no setting.
- Ads/telemetry re-audit (diff only, code read 2026-12-26): Disable ads
  (default ON) nulls the sponsored NTP takeover wallpaper factory and
  forces the Rewards ads signup dialog check false. Disable telemetry
  (default ON) forces brave.p3a.enabled and brave.stats.reporting_enabled
  off at every start, crash-upload consent reported not permitted and
  its writer pinned false, install-referrer promo/attribution mapping
  returns null. Strip tracking parameters (default ON) cleans copied/
  shared links: utm_* plus gclid/gbraid/wbraid/fbclid/msclkid/twclid/
  dclid/igshid/mc_eid/vero_id/_openstat, si on YouTube/Spotify only.
  No ad/tracker SDK or endpoint is added by any patch in this fork;
  Brave Origin, Userscripts and the DNS filter stay cut. First-party
  Brave/Chromium traffic that patches do not remove: update/component
  checks, Safe Browsing, sync/search suggestions if enabled, Rewards/
  News/Wallet/Leo if the user turns them on, and the sites visited.
  No absolute-zero claim.
- Tracker/data verdict for this diff: clean. Resource XML + one colour
  and the AMOLED colour remap only; no new hosts, permissions,
  identifiers or data collection.

## 2026-12-26 Dynamic site-coloured bars (v3.4.10)

- Cause of the black bars: Chromium's TopUiThemeColorProvider
  .isThemingAllowed(Tab) disallows a site's theme-color in night mode
  (allowThemingInNightMode=false for the tabbed activity), so the status
  bar, top toolbar and bottom search/menu bar fall back to the default
  dark surface colour, which AMOLED remaps to pure black. Before
  AMOLED/night mode the same bars coloured dynamically per site from
  theme-color (e.g. APKMirror #FF8B14 orange, top and bottom). No Brave
  setting controls this; Appearance > Dynamic colors is the system
  palette, not the site colour.
- New patch **Dynamic site-coloured bars** (default ON, 18 patches):
  fingerprint isThemingAllowed by shape (Tab param, kept
  isNativePage/isIncognito calls, the only invoke-static (Context)Z =
  ColorUtils.inNightMode, the only Tab ()Context call; unique in the
  official Brave 1.101.68 Bravearm64Universal.apk dex, t0l.q). The patch
  forces that inNightMode result to false and changes nothing else:
  incognito/native pages keep the default colour, the too-bright
  theme-colour guard stays, icon tint and status-bar contrast are still
  Chromium's choice from the site colour. No colour is hardcoded.
- AMOLED black theme is kept (interior dark surfaces pure black, still
  default OFF/opt-in); it no longer decides the bars. Its description
  now says so. Dark launcher icon high-quality foregrounds from 3.4.9
  are untouched.
- Tracker/data verdict for this diff: clean. One const/16 instruction in
  one Brave method plus docs/version strings; no new hosts, permissions,
  identifiers, clipboard/input access or data collection.

## 2026-12-26 Muse-style bar fade (v3.4.11, replaces Dynamic site-coloured bars)

- Бос device verdict on 3.4.10 / BOS 1.0.50: dynamic site colour worked
  where a site gives a theme-color (APKMirror orange top and bottom) and
  stayed a black strip where it does not (Vrbo, Telegram, BigGym, Brave
  Search). His call: no site adaptation for any site -- a Muse-style
  transition for all sites instead: gradient into black upward in dark
  mode, into white upward in light mode, and no separating strip/line
  between the very bottom and the search bar.
- Dynamic site-coloured bars patch removed. New patch **Muse-style bar
  fade** (default ON, still 18 patches):
  1. isThemingAllowed(Tab) forced false for every site (same fingerprint
     as 3.4.10), so status/top/bottom bars keep Brave's own default
     colour on APKMirror too -- sites never colour the bars.
  2. ChromeTabbedActivity.onResume hooks extension BarsFade.install:
     top gradient overlay (opaque black dark / white light at the top,
     smootherstep alpha to zero below the status bar, no step or line),
     bottom gradient behind the bottom toolbar fading the page into the
     toolbar background colour, navigation bar set to that colour and
     its divider transparent -- no line between bottom edge and search
     bar. Overlays never consume touches; hidden in fullscreen video.
- Technical maximum stated honestly: an Android status/navigation bar
  colour is a single solid int, a gradient inside the status bar itself
  is not possible by patch. The overlay covering the status-bar area
  and dissolving into the content is the maximum achievable and reads
  as the Muse top fade. Light/dark follows the system night mode.
- AMOLED black theme kept (interior pure black, still opt-in); with it
  the bottom toolbar/nav are pure black and the fade meets them
  seamlessly. Dark launcher icon HQ untouched.
- Tracker/data verdict for this diff: clean. No new hosts, permissions,
  identifiers, clipboard/input access or data collection; the extension
  only draws two gradient views and sets bar colours.

## 2026-12-26 Muse-style bar fade top-only (v3.4.12)

- Bos verdict on 1.0.51: no bottom fade at all; fade only at the top and
  only above the website header -- the 1.0.51 fade covered the website
  header so it was not visible what happens in it.
- BarsFade: bottom gradient view removed entirely (navigation bar still
  takes the bottom toolbar colour, divider transparent, so no separating
  line under the search bar). Top overlay height is now exactly the
  status-bar height, gradient opaque black (dark) / white (light) at the
  very top dissolving to zero alpha with zero slope at the bottom of the
  status bar, right where the website header begins. Header untouched.
- Same 18 patches, same defaults, site theming still off for all sites,
  AMOLED and HQ dark launcher icon kept. No new hosts, permissions,
  trackers or data collection. Not device-tested.

## 2026-12-26 No dark strip under the search bar (v3.4.13)

- Bos on 1.0.52: top fade understood/confirmed (only above the website
  header, in the status-bar zone with clock/battery, like Muse); bottom
  bar takes a colour (orange on APKMirror, other colours elsewhere) and
  under the search bar there is a dark strip that must not be there.
- Cause, measured on his frames: the strip is a darker shade of the bar
  colour (orange #F86811 bar -> #622A05 strip; navy #242632 -> #0F1014).
  That is Android navigation-bar contrast enforcement (default on since
  API 29) darkening the navigation colour below the toolbar, plus a
  one-shot onResume sync that Chromium overwrote on site/tab change.
- BarsFade: setNavigationBarContrastEnforced(false) and
  setStatusBarContrastEnforced(false); navigation colour re-synced to
  the bottom toolbar colour (Chromium's own navigation colour adopted
  when it recolours, toolbar/container background otherwise) a few
  times a second and after layout; bottom filler view in that colour
  over the gesture inset for edge-to-edge windows; divider transparent.
  Bar colour itself unchanged, whatever colour it has. Filler hidden in
  fullscreen / when no bottom toolbar is shown. Top overlay unchanged:
  exactly status_bar_height, above the header, header never covered.
- Same 18 patches, same defaults (Muse-style bar fade ON, AMOLED
  opt-in OFF), HQ dark launcher icon kept. No new hosts, permissions,
  trackers or data collection; the extension only draws the top
  gradient and bottom filler and sets bar colours. Not device-tested.

## 2026-12-26 Bottom exactly one colour to the end of the screen (v3.4.14)

- Bos on 1.0.53: the lower bar still differs in colour from the search
  bar; it must be one colour to the end of the screen. Measured on his
  APKMirror frame: search pill #F88640, bar #F86811 - the pill is a
  lighter shade, and the navigation colour Chromium sets is not always
  the visible bar colour.
- BarsFade: the visible bottom toolbar colour now wins and is forced,
  reapplied on every sync (Chromium resets on site/tab change), on the
  navigation colour, bottom filler, window background, the bottom bar
  and its container, and the search pill tinted to exactly that colour
  with its rounded shape kept. Contrast enforcement stays off, divider
  transparent. Top fade above the header unchanged.
- Same 18 patches, same defaults, AMOLED and HQ dark launcher icon
  kept. No new hosts, permissions, trackers or data collection.
  Not device-tested.

## 2026-12-26 Search pill stays stock, strip takes bar colour (v3.4.15)

Bos on 1.0.54: everything one shade is wrong -- do not change the search
bar itself, it stays as it is; only the bottom strip takes the colour
around the address pill. BarsFade: pill tinting removed, bar/container/
window background no longer recoloured; navigation colour + bottom
filler only, in the bottom bar background colour around the pill, to
the end of the screen. Same 18 patches/defaults. No new hosts,
permissions or data collection. Not device-tested.

## 2026-12-26 Transparent status bar + Muse fade (v3.4.16)

Bos on 1.0.55: nothing changed on device, black strip remained.
Cause: solid black status bar, page did not draw under it, gradient
confined to that zone was invisible on black. Fix: status bar
transparent, edge-to-edge top (decorFitsSystemWindows false, layout
fullscreen), page shows through under clock/battery, fade overlay
status+24dp alpha 0.92*(1-t)^3 ending at the top of the website
header, header buttons visible/tappable, overlay never eats touches,
reapplied on sync. Bottom unchanged from 1.0.55 (pill stock, strip
colour around pill). No new hosts/permissions/trackers. Not
device-tested.

## 2026-12-26 Dark icon gradient like the Phone icon (v3.4.17)

- Bos on 1.0.55 dock screenshot: Brave background exactly like the Phone
  icon -- top a little lighter, bottom falling into shadow, icon looks
  convex. Measured on his frame: Phone visible gradient about #2f top to
  #11 bottom (Brave flat #262626 rendered #20 in the same frame).
- DarkLauncherIconPatch: night background is now a gradient drawable
  (#383838 -> #262626 centre -> #141414 over the icon canvas, so the
  visible centre spans about #31 to #19) instead of the flat colour.
  Foreground PNGs (all 5 densities) regenerated from the approved HQ
  artwork: dark fill shifted by the same gradient per canvas height,
  weight by desaturation so orange pixels and HQ edges stay untouched,
  white gaps inside the lion take the gradient, near-white left = 0.
- Same 18 patches/defaults, transparent status bar + Muse fade from
  v3.4.16 kept. No new hosts, permissions, trackers or data collection.
  Not device-tested.

## 2026-12-26 Top bar really transparent + bigger lion (v3.4.18)

- Bos on 1.0.57: top bar did not change at all on device, black strip
  stayed; icon looks good but smaller than the neighbouring dock icons.
- Root cause checked in the official Brave 1.101.68 APK: targetSdk 37,
  Android 15+ edge-to-edge enforced, setStatusBarColor ignored. The
  black strip is Chromium's edge_to_edge_base_layout top padding
  (status-bar inset) painted with the theme colour, page padded below
  it; no status_bar_scrim resource exists. BarsFade now clears that
  top padding on every sync (Chromium reapplies it on inset changes),
  so the page draws under the clock/battery with the Muse fade over
  it. Bottom unchanged.
- Dark icon foregrounds regenerated with the lion scaled x1.22 about
  the centre (supersampled from the xxxhdpi HQ artwork), gradient fill
  re-matched by final canvas height, no near-white left, HQ edges kept.
- Same 18 patches/defaults. No new hosts, permissions, trackers or
  data collection. Not device-tested.

## 2026-12-26 Icon back to 1.0.57, top fade removed (v3.4.19)

- Bos on 1.0.58: the top bar still did not change at all, and the
  enlarged dock lion looked strange -- better as it was. Icon PNGs
  reverted byte-identical to v3.4.17 (1.0.57 gradient like the Phone
  icon, original lion size).
- Top bar deep check in the official Brave 1.101.68 APK
  (Bravearm64Universal.apk, sha256 622c5d62...): Chromium paints the
  status-bar zone itself. EdgeToEdgeBaseLayout.onDraw fills the
  statusBar rect with the theme colour (paint set by the system-bar
  colour helper), its onApplyWindowInsets pads the base layout by
  the status inset, and EdgeToEdgeControllerImpl additionally pads
  android.R.id.content. setStatusBarColor is ignored at targetSdk
  37. Chromium's own top edge-to-edge ("top scalp") is behind the
  EdgeToEdgeTopInset feature -- default off in Brave -- and even
  then only for native pages or pages opting in via viewport-fit
  (EdgeToEdgeUtils.supportsEnableTopEdgeToEdge). The 1.0.58 fix
  cleared only the base-layout padding, one of three layers, which
  is why nothing changed on device. Making the page draw under the
  clock/battery would require enabling that feature plus forcing
  page opt-in and the scalp state machine inside Chromium -- not
  provable by patch, so the fade overlay and transparent-status-bar
  calls are removed instead of promised again. Patch renamed
  "Muse-style bar fade" -> "Bars without site colour": site theming
  stays off and the bottom strip sync (working, Bos-approved in
  1.0.55) is kept unchanged. Same 18 patches/defaults. No new
  hosts, permissions, trackers or data collection. Not device-tested.

## 2026-12-26 Dynamic site-coloured bars back (v3.4.20)

- Bos on 1.0.59 (APKMirror screenshot, orange header, black top and
  bottom bars): bring Dynamic Color back, better than a constant
  black bar on top.
- Restored exactly the 1.0.50 / v3.4.10 mechanism: the patch no
  longer forces TopUiThemeColorProvider.isThemingAllowed(Tab) to
  false; it forces only the ColorUtils.inNightMode(Context) result
  inside it to false, so night mode no longer discards each site's
  theme-color. Status bar, top bar and bottom search/menu bar
  follow the site colour per site, nothing hardcoded; incognito
  and native pages keep the default, the too-bright guard and
  Chromium icon-contrast choice stay stock.
- Patch renamed back "Bars without site colour" -> "Dynamic
  site-coloured bars", default on. Bottom strip sync unchanged:
  search pill stock, only the strip below the bar takes the colour
  around the address pill to the end of the screen, divider
  transparent. Dark launcher icon as in 3.4.19 untouched (PNGs not
  in this diff). AMOLED description fixed to say the bars follow
  each site's colour again.
- Tracker/data verdict for this diff: clean. One const/16 in one
  Brave method plus name/description/docs/version strings; no new
  hosts, permissions, identifiers or data collection.

## 2026-12-26 Floating round search pill, shell removed (v3.4.21)

- Bos: remove the bottom bar shell completely, only a round floating
  pill; first check whether a native Chrome bottom toolbar shell
  (round omnibox row + second button row) exists in Brave 1.101.68
  to enable by patch/flag instead of the Brave shell.
- Code check in the official Bravearm64Universal.apk 1.101.68
  (sha256 622c5d62339459de40ac93c1be51e02bf80f04dad5b93c0ec864d38ce2ace2aa):
  no such combined native shell. Chrome's bottom omnibox
  (BottomOmnibox, AddressBarPreference/AddressBarSettingsFragment,
  omnibox.is_in_bottom_position) is already the row Bos uses. The
  second-row bottom toolbar (BrowsingModeBottomToolbarLinearLayout,
  bottom_toolbar_buttons, BookmarksButton, SearchAccelerator inside
  BraveScrollingBottomViewResourceFrameLayout) is mutually exclusive
  with it by Brave code: its enabled check returns false when the
  omnibox is at the bottom (brave_bottom_toolbar_enabled prefs), and
  the bottom_container_slot is hidden when that toolbar is on. Both
  rows together are not a flag/default; forcing them would fight
  slot visibility, controls height and insets. No floating/rounded
  omnibox feature flag exists in the dex (FloatingPillContainer is
  the IPH pill component, not an omnibox shell).
- Fallback maximum shipped: new default-on patch "Floating round
  search pill" (19 patches). BarsFade floating mode: toolbar and
  bottom-strip containers transparent, divider/shadow hidden, no
  filler, navigation colour transparent; address pill fully round
  (corner radius half height), margins 14dp left / 10dp right /
  4dp top / 8dp bottom, stock shade re-read whenever Chromium
  recolours the pill, tab/menu icons untouched, dynamic top bar
  kept. Honest barrier: Chromium reserves the bottom strip for the
  controls, the page does not draw around the pill; that strip shows
  the window colour. Keyboard/insets/rotation are risk areas.
- Dark launcher icon untouched (PNGs not in this diff). Tracker/data
  verdict for this diff: clean. View styling only in the extension
  plus one onResume hook; no new hosts, permissions, identifiers or
  data collection. Not device-tested.

## 2026-12-26 Floating pill reverted, pill+tab shifted right (v3.4.22)

- Bos tested BOS 1.0.61 / v3.4.21 on device (screenshot
  2026-12-26 21:07, frankjol.nl): the pill looked unchanged, shell
  still there. He said revert it. FloatingPillPatch.kt deleted,
  BarsFade floating mode removed (installFloating, syncFloating,
  clearShell, roundPill and helpers); bottom bar back exactly as
  in BOS 1.0.60 / v3.4.20: shell kept, dynamic site colour top
  and bottom, stock pill shade and shape, strip below in the
  colour around the pill to the end of the screen, divider
  transparent, no filler change. Back to 18 Brave patches,
  defaults as 1.0.60 (AMOLED opt-in, default off).
- Only new wish, clarified by Bos: move the search bar and the
  tab button right towards the three-dot menu (not the buttons
  towards the search bar); menu stays at the right edge, gaps
  between pill, tab button and menu minimal, compact on the
  right. Implemented in BarsFade.compactRight, called from the
  existing bottom sync of the Dynamic site-coloured bars patch:
  pill translationX +16dp, tab button +12dp, menu untouched.
  Tab button identified as the second-rightmost small clickable
  button right of the pill (pill subtree, incl. the Brave lion,
  excluded); if fewer than two such buttons are found, only the
  pill shifts. Absolute translation, reapplied on the watch
  tick; touch area moves with the view, target size unchanged.
  RTL layouts are left alone. Chromium positions these views in
  its own toolbar onLayout, so translation is the maximum a
  patch can do without fighting layout/insets/keyboard; the
  pill does not grow, so the left shell space grows by the
  shift. Honest limit stated to Bos, not device-tested.
- Dark launcher icon untouched (PNGs not in this diff, gradient
  and size as in 1.0.59/1.0.60). Tracker/data verdict for this
  diff: clean. View translation only in the extension plus
  description/docs/version strings; no new hosts, permissions,
  identifiers or data collection.

## 2026-12-30 Upstream v4.0.0 + held v3.6 cherry-pick (v3.4.24)

Bos confirmed all audited updates. Brave slice only, no full merge, no other
apps, no Origin/Userscripts/DNS, no build-infra import: the fork stays on
Morphe patcher 2.3.0 / plugin 2.1.0, so no newer Manager is required and the
approved look (dark gradient launcher icon, stock bottom pill, Dynamic Color
bars, AMOLED default-off) and targets 1.101.68/67/66/63 are untouched.

- Disable telemetry: upstream v4.0.0 write-filter on PrefService.setBoolean
  forces brave.p3a.enabled and brave.stats.reporting_enabled to false on
  every Java write. Pure blocking, no new data flow. (Also shipped alone as
  v3.4.23 earlier the same day; included here so this release is complete.)
- New, all default-off: Choose long-press menu entries (choices in own
  MODE_PRIVATE prefs, fail-open to stock menu), External download manager
  (Brave only here; hands URL + Referer + file name to the app picked in the
  chooser, no cookies; the mozilla.org strings are a local intent-resolution
  probe to exclude browsers, never fetched), Scroll with volume keys (Brave
  activity only, GeckoView/Firefox branch removed; local key translation,
  scan code zeroed).
- Held v3.6 set, all default-off: Fullscreen mode, Allow incognito
  screenshots, Custom new tab wallpaper, Four-column new tab tiles, Auto-hide
  toolbar with accessibility services (upstream default true flipped to
  false). Keep toolbar visible moved onto the shared browser-controls hook
  Fullscreen uses (same mapping, still default-off) to avoid double-mapping
  the constraints getter.
- Defaults on: Disable ads, Disable telemetry, Hide promotional prompts,
  Stop promo notifications, Strip tracking parameters (explicit; upstream
  flipped it off), Dark launcher icon, Dynamic site-coloured bars. AMOLED
  and the eight new patches default off. 26 named patches.
- Tracker/data verdict for this diff: clean. No new hosts fetched, no
  permissions (extension manifests are empty stubs), no identifiers, no
  network code in the new extensions; storage is own MODE_PRIVATE prefs.
  Not device-tested.

## v3.4.25 (2026-12-30) — Custom new tab wallpaper empty-safe

Device failure on BOS 1.0.82 (Brave 1.101.68, Manager 2.13.0, Patcher
2.9.2): 23 patches ran, Custom new tab wallpaper failed with option value
"" failing validation for wallpaperFile. Shipped patches-list proves the
patch was default-off (7 of 26 Brave patches default-on), so the selection
was saved/manual, not Enable recommended. Root cause: the option was
required=true with default "" and a non-blank validator, so ticking the
patch without choosing an image always failed the whole patch run.
Fix: option required=false, blank valid, asset step and bytecode patch
both no-op on blank; with a chosen PNG/JPG/WebP the patch behaves exactly
as v3.4.24. Patch stays opt-in default-off, all 8 new patches kept.
Diff audit: no network, hosts, permissions, identifiers or trackers;
defaults and approved look untouched. Not device-tested.

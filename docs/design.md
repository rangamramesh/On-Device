# Design: Figma → code

Figma file: **Gemma Router — App Design (Material 3)** (https://www.figma.com/design/FNDvC8mHKdeLHynDoVdhSR).
The app follows it as of the M3 redesign PR.

| Figma | Code |
| --- | --- |
| Primitives + Color · Light / Color · Dark variables | `ui/theme/Color.kt` (`Palette`), `ui/theme/Theme.kt` (`LightColors`, `DarkColors`); follows the system dark setting |
| Text styles (M3 type scale, Roboto) | `ui/theme/Type.kt` (`Typography()` = M3 baseline) |
| shape/* variables | `GemmaShapes` (4 / 8 / 12 / 16 / 28 dp) |
| Icons | `ui/theme/AppIcons.kt` |
| Source Badge | `SourceBadge` in `ui/components/ChatBubble.kt` |
| Message (User / Assistant / Streaming) | `MessageBubble` in `ui/components/ChatBubble.kt` |
| Composer (Empty / Typing / Generating / Listening) | `ui/components/Composer.kt` |
| Banner (Info / Warning / Error), Metric Card | `ui/components/Common.kt` |
| 01 Welcome | `ui/screens/WelcomeScreen.kt` (first launch only) |
| 02–05 Chat, drawer, "Answer with" | `ui/screens/HomeScreen.kt` |
| 06 Benchmark | `benchmark/BenchmarkScreen.kt` |
| 07 Models, 08 terms dialog | `benchmark/ModelsSection.kt` (`ModelsScreen`) |
| States: loading, no model, load error, listening, phone-only error | `HomeScreen.kt` (`ChatPane` states, error answers as Error banners with Retry) |
| Tablet | ≥ 840 dp wide: permanent drawer + chat capped at 840 dp (`HomeScreen.kt`) |

Accessibility: every text/background colour pair passes WCAG AA 4.5:1 in both themes (`RedesignTest`);
icon buttons have content descriptions; the source badge uses an icon + text, not colour alone.

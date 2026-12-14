// MI-jeloles [AI4] (OE MI-szabalyzat, 1. sz. melleklet III.): a fajlban
// Anthropic Claude (Claude Code, Opus 5.5) segitsegevel keszult:
//   - a felhasznaloi felulet atdolgozasa (2026.11.28.)
// Sajat atnezessel es a tesztek futtatasaval ellenorizve. Reszletek: README.md, "AI usage".

package com.d2xcp0.sfm_vc_ocv.ui.theme

import androidx.compose.ui.graphics.Color

// Az alkalmazas palettaja: minden szin itt van definialva (az XML-temaban: res/values/colors.xml).
// Kontraszt (WCAG 2.x): Beige a Brown-on ~4,7:1, DarkBrown a Beige-en ~11:1, a BeigeDark-on ~9,5:1.
val Beige = Color(0xFFF5EBDD)       // hatter
val BeigeDark = Color(0xFFE8D9C4)   // fejlec / TopAppBar hatter
val Brown = Color(0xFF8B5E3C)       // gombok
val DarkBrown = Color(0xFF3E2A1E)   // szoveg, ikonok, fejlec cime es nyila

// Teljes kepernyos kepnezo hattere (a fenykep miatt fekete)
val ImageViewerBackground = Color(0xFF000000)

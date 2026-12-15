package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Palette;

/**
 * The app's colours. They follow the system's light/dark setting (Theme.refresh calls {@link #apply}): graphite surfaces in the dark,
 * light grey with white cards in the light, plus an accent that follows the loaded driver (see Theme). Screens read these when they are
 * built, so they are plain fields, not constants. The dark values are the original ones; contrast against CARD in brackets.
 */
final class Colors {
    private Colors() {}

    static boolean DARK = true;

    // dark: graphite. light: page F3F5F8, cards white.
    static int BG = 0xFF0F1013, CARD = 0xFF1A1C21, LINE = 0xFF26292F, RAISED = 0xFF2F333A;
    static int TEXT = 0xFFF4F5F7;       // body text (dark 15.6:1, light 16:1)
    static int SUB = 0xFF9BA0A8;        // secondary text (dark 6.5:1, light 6.2:1)
    static int DIM = 0xFF6B7078;        // UI only, never text: off track, outlines (3.4:1 / 3.1:1)
    static int DANGER = 0xFFFF8F85;     // destructive actions: always with a word (6.2:1 / 6.9:1)
    static int WARN = 0xFFF2B65A;       // needs attention: always with a word or "!" (9.4:1 / 5.6:1)
    static int OVERLAY = 0xFF353A43;    // layer 3 fill (bubble, dialogs)
    static int THUMB = 0xFF565B66;      // the raised thumb of a segmented control
    static int RECESSED = 0xFF121418, RECESSED2 = 0xFF101216;   // wells cut into a card
    static int CHECKWELL = 0xFF101216;  // an empty tick box: a little lighter than the other wells in the dark theme
    static int INK = 0xFF0F1013;        // glyph on a filled mark (= page colour)
    static int SHADOW = 0x80000000;     // drop shadow colour
    static int SHADOW_STRENGTH = 0xFF;  // how much of a raised view's own shadow shows (0..255): full on dark, half on the light theme, where the same shadow looks heavy
    static int ACCENT, ACCENT_TEXT, ACCENT_DEEP;   // follow the loaded driver (Theme.applyBase)
    static {
        Palette.Accent a = Palette.from(Palette.BASE_INDIGO, true);
        ACCENT = a.fill; ACCENT_TEXT = a.text; ACCENT_DEEP = a.deep;
    }

    /** Switch every surface and text colour to the dark or the light set. Accents are set by Theme.applyBase afterwards. */
    static void apply(boolean dark) {
        DARK = dark;
        if (dark) {
            BG = 0xFF0F1013; CARD = 0xFF1A1C21; LINE = 0xFF26292F; RAISED = 0xFF2F333A;
            TEXT = 0xFFF4F5F7; SUB = 0xFF9BA0A8; DIM = 0xFF6B7078; DANGER = 0xFFFF8F85; WARN = 0xFFF2B65A;
            OVERLAY = 0xFF353A43; THUMB = 0xFF565B66; RECESSED = 0xFF121418; RECESSED2 = 0xFF101216; CHECKWELL = 0xFF181A1F;
            INK = 0xFF0F1013; SHADOW = 0x80000000; SHADOW_STRENGTH = 0xFF;
        } else {
            BG = 0xFFF3F5F8; CARD = 0xFFFFFFFF; LINE = 0xFFDDE2E9; RAISED = 0xFFE9EDF3;
            TEXT = 0xFF14171C; SUB = 0xFF566070; DIM = 0xFF8A93A0; DANGER = 0xFFB3261E; WARN = 0xFF8A5A00;
            OVERLAY = 0xFFFFFFFF; THUMB = 0xFFFFFFFF; RECESSED = 0xFFE6EAF0; RECESSED2 = 0xFFE9EDF3; CHECKWELL = 0xFFE9EDF3;
            INK = 0xFFFFFFFF; SHADOW = 0x33000000; SHADOW_STRENGTH = 0x80;
        }
    }
}

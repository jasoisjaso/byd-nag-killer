package au.jaso.naglab;

/**
 * Single-file branding & distribution config for BYD Pulse.
 * Keeping all brand-specific constants here lets upstream Nag Killer merges
 * and cherry-picks back to m1ckyb/byd-nag-killer stay conflict-free.
 */
final class BrandConfig {
    static final String APP_NAME = "BYD Pulse";
    static final String PACKAGE_ID = "au.m1ckyb.bydpulse";
    static final String REPO_URL = "https://github.com/m1ckyb/BYDPulse";
    static final String REPO_DISPLAY = "github.com/m1ckyb/BYDPulse";
    static final String APK_NAME = "bydpulse.apk";
    static final String USER_AGENT = "BYDPulse";
    static final String WATCHDOG_PREFIX = "bydpulse_watchdog";
    static final String WATCHDOG_ASSET = WATCHDOG_PREFIX + ".sh";
    static final String UPDATE_TMP = "/data/local/tmp/bydpulse-update.apk";
    static final String UPDATE_LOG = "/data/local/tmp/bydpulse-update.log";

    // BYD Pulse "Cyber-Obsidian Automotive" palette (matches main BYDPulse web app)
    static final int BG = 0xFF050812;             // --bs-body-bg
    static final int CARD = 0xFF0F172A;           // .card (Slate-900)
    static final int SHEET = 0xFF0D1526;          // modal surface
    static final int LINE = 0xFF1E293B;           // card border & dividers (Slate-800)
    static final int RAISED = 0xFF1A253A;         // controls / tracks on navy cards
    static final int TEXT = 0xFFF1F5F9;           // --bs-body-color (Slate-100)
    static final int SUB = 0xFF94A3B8;            // secondary text (Slate-400)
    static final int DIM = 0xFF475569;            // muted outlines / tracks (Slate-600)
    static final int ACCENT = 0xFF00F0FF;         // --accent-cyan
    static final int ACCENT_PRIMARY = 0xFF0EA5E9; // --accent-primary (Sky-500)
    static final int ACCENT_TEXT = 0xFF38BDF8;    // --accent-blue (readable cyan text)
    static final int ACCENT_DEEP = 0xFF0C2D42;    // cyan-tinted active surface
    static final int GREEN = 0xFF10B981;          // --accent-emerald
    static final int WARN = 0xFFF59E0B;           // --accent-amber

    private BrandConfig() {
    }
}

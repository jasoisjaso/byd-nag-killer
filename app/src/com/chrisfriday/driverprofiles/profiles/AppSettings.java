package com.chrisfriday.driverprofiles.profiles;

/**
 * The app's own settings (not a Profile's): which backend to use, whether seat and mirror movement is on, the driving
 * side the owner chose, the home screen card and the HUD's automatic brightness. One module owns the key
 * names, the defaults and the rules for a value that was never set, so callers never see a key.
 */
public final class AppSettings {
    private final SettingsStore store;

    public AppSettings(SettingsStore store) { this.store = store; }

    // ---- backend and safety switches ------------------------------------------------------------------

    /** Debug builds only: use the real backend instead of the in-app fake car. Read on the next start, so written at once. */
    public boolean devRealCar() { return store.getBoolean("dev_real_car", false); }
    public void setDevRealCar(boolean real) { store.putBooleanNow("dev_real_car", real); }


    /** The driving side the owner (or the probe) chose: "left" or "right", or null while never chosen. */
    public String driverSide() { return store.getString("driver_side", null); }
    /** Anything but "right" is "left". */
    public void setDriverSide(String side) { store.putString("driver_side", "right".equals(side) ? "right" : "left"); }

    /** The owner's choice about showing only validated fields, or null while never chosen (the build decides then). */
    public Boolean validationGate() { return store.contains("validation_gate") ? store.getBoolean("validation_gate", false) : null; }
    public void setValidationGate(boolean on) { store.putBoolean("validation_gate", on); }

    /** The owner of a car the app has no definition for chose to use the settings validated on the Sealion 7 Premium, unchecked on their own car. */
    public boolean useReferenceSettings() { return store.getBoolean("use_reference_settings", false); }
    public void setUseReferenceSettings(boolean on) { store.putBoolean("use_reference_settings", on); }

    // ---- the home screen card ---------------------------------------------------------------------------

    /** How many drivers the home screen card can be set to show: two on a card the size of BYD's small ones, up to four on one as wide as its largest. */
    public static final int[] CARD_DRIVER_CHOICES = {2, 3, 4};

    /** Always one of the choices' range, whatever is stored: the card has no layout for more. */
    public int cardDrivers() {
        return Math.max(CARD_DRIVER_CHOICES[0], Math.min(CARD_DRIVER_CHOICES[CARD_DRIVER_CHOICES.length - 1], store.getInt("home_card_drivers", CARD_DRIVER_CHOICES[0])));
    }
    public void setCardDrivers(int n) { store.putInt("home_card_drivers", n); }

    // ---- automatic HUD brightness -----------------------------------------------------------

    /** Set by the HUD's Automatic brightness fields when a profile is loaded or edited; the service reads it every few seconds. */
    public boolean hudAuto() { return store.getBoolean("hud_auto", false); }
    public int hudAutoMinimum() { return store.getInt("hud_auto_min", 3); }
    public int hudAutoMaximum() { return store.getInt("hud_auto_max", 9); }
    public void setHudAuto(boolean on, int minimum, int maximum) {
        store.putBoolean("hud_auto", on);
        store.putInt("hud_auto_min", minimum);
        store.putInt("hud_auto_max", maximum);
        hudAutoWrites.incrementAndGet();
    }

    private final java.util.concurrent.atomic.AtomicInteger hudAutoWrites = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Changes each time the three are written (not kept past the app's process), so the service starts a drive's look at the light afresh: a hand on the
     * HUD's control no longer stops it once the owner has chosen again.
     */
    public int hudAutoGeneration() { return hudAutoWrites.get(); }
}

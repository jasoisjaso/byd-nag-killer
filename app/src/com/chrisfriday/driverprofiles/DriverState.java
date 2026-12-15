package com.chrisfriday.driverprofiles;

/**
 * What the screens are showing, kept for the debug DUMP that the scenario scripts read. The screens say what they are doing through these methods; the dump
 * only reads. Nothing in the app's own behaviour reads this. Safe from any thread.
 */
final class DriverState {
    private DriverState() {}

    private static volatile String screen = "", picker = "closed", startupPicker = "closed";

    /** ProfilesActivity drew this screen ("picker", "settings", "new", "phone", "edit:&lt;id&gt;"); {@code pickerOpen} when it is the picker. */
    static void shown(String kind, boolean pickerOpen) { screen = kind; picker = pickerOpen ? "open" : "closed"; }

    /** ProfilesActivity is gone. */
    static void screenClosed() { screen = ""; picker = "closed"; }

    static void startupPickerOpen() { startupPicker = "open"; }
    static void startupPickerDismissed(String why) { startupPicker = "dismissed: " + why; }
    /** The full-screen picker was destroyed without being answered. */
    static void startupPickerClosed() { startupPicker = "closed"; }

    /** The screen ProfilesActivity last drew, or "" when it is closed. */
    static String screen() { return screen; }
    /** The Drivers screen's picker: "open" or "closed". */
    static String picker() { return picker; }
    /** The start-up picker on its own: "open", "dismissed: &lt;why&gt;" or "closed". */
    static String startupPicker() { return startupPicker; }
}

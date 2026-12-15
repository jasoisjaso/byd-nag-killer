package com.chrisfriday.driverprofiles;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chrisfriday.driverprofiles.profiles.Navigation;
import com.chrisfriday.driverprofiles.profiles.CarBackend;
import com.chrisfriday.driverprofiles.profiles.Profile;
import com.chrisfriday.driverprofiles.profiles.ProfileLoader;
import com.chrisfriday.driverprofiles.profiles.ProfileStore;
import com.chrisfriday.driverprofiles.profiles.Roster;

import java.io.IOException;

/**
 * What a screen of the Profiles app needs from the window it is drawn in: the building blocks every screen shares, the roster, and the
 * one call that puts a finished page on show. The screens ({@link PhonePickerScreen} and the ones that follow) are plain classes that build a
 * page from this; {@link Navigation} still decides which screen is showing, and {@link ProfilesActivity} is the only host.
 */
interface ScreenHost {
    Activity activity();
    Roster roster();
    ProfileStore store();
    /** What the header's extra button does on the fake car, else null. */
    Runnable simulatedPanel();
    /** A screen other than a driver's edit screen is about to show: forget the edit screen's state. */
    void leaveEdit();
    void toast(String s);
    AlertDialog.Builder dialog();
    AlertDialog show(AlertDialog.Builder b);
    /** The Settings screen is the one showing. */
    boolean onSettings();
    /** How far down a screen's scroller is, or is about to be if it was rebuilt a moment ago. */
    int scrolledTo(ScrollView sv);
    /** Put a rebuilt screen's scroller where the old one was. */
    void keepScroll(ScrollView sv, int y);
    /** The car report, built off the main thread and shown. */
    void runReport();
    CarBackend car();
    ProfileLoader loader();
    /** Draw the page on show again, from what the store has now. */
    void reload();
    /** Load a driver, as the Load button does. */
    void load(Profile p);
    /** The small pill the Drivers screen puts on a card. */
    View chip(String label);
    /** A driver's one-line summary. */
    String summary(Profile p);
    /** True once, if this driver was loaded a moment ago, so their ring draws itself in. */
    boolean takeJustLoaded(String id);
    /** A driver was deleted from the position {@code at}: show the Drivers screen, their card leaving from there. */
    void deleted(Profile p, int at);
    /** Draw again, fading from how the page looked: for a change that recolours all of it. */
    void crossfade(Runnable redraw);
    /** The guided car probe. */
    void runProbe();
    EditText input(String hint, String value);
    /** The Drivers screen. */
    void showPicker();
    /** A driver's edit screen, on one of its tabs. */
    void showEdit(Profile p, int tab);
    /** Run on the main thread. */
    void post(Runnable r);
    int dp(float v);
    /** A narrow window: the two-pane screens stack. */
    boolean compact();
    /** The padding the shadows of cards need, in dp, inside a scroller. */
    int shadowPad();
    LinearLayout outer();
    TextView text(String s, float sp, int color, boolean bold);
    TextView largeTitle(String s);
    View iconDisc(String type, boolean dashed);
    ScrollView scroller(View child);
    /** A scroller that clips what it draws to its own box. */
    ScrollView clippedScroll();
    LinearLayout.LayoutParams scrollLp(int w, int h, float weight);
    /** Put a finished page on show and tell Navigation which screen it is. */
    void screen(View page, Navigation.Screen next);
    /** A save that did not work: say why. */
    void fail(IOException e);
}

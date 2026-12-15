package com.chrisfriday.driverprofiles;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;

import com.chrisfriday.driverprofiles.profiles.CardSwitch;
import com.chrisfriday.driverprofiles.profiles.Lang;
import com.chrisfriday.driverprofiles.profiles.Palette;
import com.chrisfriday.driverprofiles.profiles.Profile;

import java.io.IOException;
import java.util.List;

/**
 * The card on the car's home screen: the drivers loaded most recently, two to four of them (photo or initials, and name; a tap loads that
 * driver), and a way into the app.
 *
 * The car's card strip takes a widget only from a few package names written into its software (SPEC 8), so the widget belongs to a second tiny
 * app under one of them (homecard/). That app only passes on what is drawn here: the layout, pictures, words and tap actions are all this app's,
 * so the add-on holds nothing and rarely needs to change. The card is sent again whenever what it shows may have changed. Settings installs and
 * removes the add-on ({@link HomeCardAddon}), which is what puts the card on the screen and takes it off.
 */
final class HomeCard {
    static final String ADDON = "com.byd.mycar.ts";
    private static final String INBOX = "com.chrisfriday.driverprofiles.homecard.CardInbox";

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Context app;
    private static final Runnable send = () -> send(app);

    private HomeCard() {}

    static CardSwitch.Card state(Context c) {
        PackageManager pm = c.getPackageManager();
        android.content.pm.PackageInfo info;
        try { info = pm.getPackageInfo(ADDON, 0); }
        catch (PackageManager.NameNotFoundException e) { return CardSwitch.Card.NOT_INSTALLED; }
        // BYD's own card app has this name on the car (a system app, far newer than ours): Android would refuse the install as a downgrade, and replacing it needs BYD's key
        if (info.applicationInfo != null && (info.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) return CardSwitch.Card.TAKEN;
        return pm.checkSignatures(c.getPackageName(), ADDON) == PackageManager.SIGNATURE_MATCH ? CardSwitch.Card.READY : CardSwitch.Card.TAKEN;
    }

    /** Something the card shows may have changed: send it again, shortly (several changes in a row make one send). */
    static void refresh(Context c) {
        app = c.getApplicationContext();
        main.removeCallbacks(send);
        main.post(send);
    }

    /** Send the card now. Nothing happens without the add-on. */
    static void send(Context c) {
        if (state(c) != CardSwitch.Card.READY) return;
        try {
            c.sendBroadcast(new Intent().setComponent(new ComponentName(ADDON, INBOX)).putExtra("views", draw(c))
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES));
        } catch (IOException | RuntimeException e) {
            Log.w(Cars.TAG, "home card not sent: " + e);
        }
    }

    private static RemoteViews draw(Context c) throws IOException {
        List<Profile> drivers = Cars.store(c).recentlyUsed(Cars.settings(c).cardDrivers());
        // the width goes by how many there are to show, not by the setting: two drivers never stretch across a wide card
        RemoteViews v = new RemoteViews(c.getPackageName(), drivers.size() > 2 ? R.layout.home_card_wide : R.layout.home_card);
        v.removeAllViews(R.id.home_card);   // the car may apply this to a card that already has its tiles
        String loaded = Cars.activeId(c);
        for (Profile p : drivers) {
            boolean active = p.id.equals(loaded);
            // the address tells the taps apart: extras alone would make them one PendingIntent
            Intent load = new Intent(c, HomeCardTap.class).setData(Uri.fromParts("driver", p.id, null)).addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
            v.addView(R.id.home_card, tile(c, face(c, p, active), p.name, Lang.t(active ? "card.load.loaded.desc" : "card.load.desc", p.name),
                    PendingIntent.getBroadcast(c, 0, load, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)));
        }
        Intent open = new Intent(c, ProfilesActivity.class).setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.addView(R.id.home_card, tile(c, appIcon(c), Lang.t("homecard.open"), Lang.t("homecard.open"),
                PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)));
        return v;
    }

    private static RemoteViews tile(Context c, Bitmap picture, String name, String description, PendingIntent tap) {
        RemoteViews t = new RemoteViews(c.getPackageName(), R.layout.home_card_tile);
        t.setImageViewBitmap(R.id.home_card_face, picture);
        t.setTextViewText(R.id.home_card_name, name);
        t.setContentDescription(R.id.home_card_tile, description);
        t.setOnClickPendingIntent(R.id.home_card_tile, tap);
        return t;
    }

    /** The app's icon, a little inside the circle the faces fill so the square looks the same weight. */
    private static Bitmap appIcon(Context c) {
        int size = Kit.dp(c, 60), edge = Kit.dp(c, 6);
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Drawable icon = c.getDrawable(R.mipmap.ic_launcher);
        icon.setBounds(edge, edge, size - edge, size - edge);
        icon.draw(new Canvas(out));
        return out;
    }

    /** The driver's avatar as the app draws it, as a picture, with a ring round whoever is loaded. Both are the same size, ring or not. */
    private static Bitmap face(Context c, Profile p, boolean loaded) {
        int size = Kit.dp(c, 60), edge = Kit.dp(c, 5), inner = size - 2 * edge;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        View avatar = Ui.avatarFor(c, p, false);
        int exactly = View.MeasureSpec.makeMeasureSpec(inner, View.MeasureSpec.EXACTLY);
        avatar.measure(exactly, exactly);
        avatar.layout(0, 0, inner, inner);
        cv.save();
        cv.translate(edge, edge);
        avatar.draw(cv);
        cv.restore();
        if (loaded) {
            Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Kit.dp(c, 2.5f));
            // this driver's own colour: the shared accent is whatever the last screen drawn was wearing, such as a driver being edited
            ring.setColor(Palette.from(p.color | 0xFF000000).fill);
            cv.drawCircle(size / 2f, size / 2f, size / 2f - ring.getStrokeWidth() / 2f, ring);
        }
        return out;
    }
}

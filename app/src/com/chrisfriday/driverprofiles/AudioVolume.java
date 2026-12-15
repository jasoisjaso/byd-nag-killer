package com.chrisfriday.driverprofiles;

import android.content.Context;
import android.media.AudioManager;

import com.chrisfriday.driverprofiles.profiles.MediaVolume;

/** The phone-style music stream, for {@link MediaVolume}: AudioManager's STREAM_MUSIC. */
final class AudioVolume implements MediaVolume.Volume {
    private final Context app;

    AudioVolume(Context app) { this.app = app; }

    private AudioManager audio() { return (AudioManager) app.getSystemService(Context.AUDIO_SERVICE); }

    @Override public int max() { AudioManager am = audio(); return am == null ? 0 : am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); }

    @Override public int current() { AudioManager am = audio(); return am == null ? 0 : am.getStreamVolume(AudioManager.STREAM_MUSIC); }

    @Override public void set(int step) { AudioManager am = audio(); if (am != null) am.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0); }
}

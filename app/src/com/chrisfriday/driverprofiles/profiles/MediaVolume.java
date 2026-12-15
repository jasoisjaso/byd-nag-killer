package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The media volume as a percentage, for any backend. The one audio setting an ordinary app can reach is the music stream
 * (AudioManager needs no permission); BYD's own slider uses CarAudioManager group volumes, which are system|signature,
 * so whether the two are the same volume is for the car to say (the validation tool settles it). The stream's own step
 * count is used: a percentage is rounded to a step ({@link Wire#volumeIndex}) and reads back within Setting.VOLUME_TOLERANCE.
 * Navigation volume, the equaliser and the sound effect have no way in for an ordinary app and stay on the fake car only.
 */
public final class MediaVolume implements CarBackend.Capability {

    /** The music stream, in its own steps. The Android adapter is AudioVolume. */
    public interface Volume {
        /** The number of the loudest step, or 0 or less when the volume cannot be reached. */
        int max();
        int current();
        /** @throws SecurityException when this app is not allowed to change it */
        void set(int step);
    }

    private final Volume volume;

    public MediaVolume(Volume volume) { this.volume = volume; }

    @Override public Setting setting() { return Setting.MEDIA_VOLUME; }

    @Override public boolean isSupported() { return volume.max() > 0; }

    @Override public Map<String, Object> read() throws CarBackend.CarException {
        int max = volume.max();
        if (max <= 0) throw new CarBackend.CarException("The media volume couldn't be read");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("level", Wire.volumePercent(volume.current(), max));
        return m;
    }

    @Override public void write(Map<String, Object> v) throws CarBackend.CarException {
        if (!(v.get("level") instanceof Number)) return;
        int max = volume.max();
        if (max <= 0) throw new CarBackend.CarException("The media volume couldn't be changed");
        try { volume.set(Wire.volumeIndex(((Number) v.get("level")).intValue(), max)); }
        catch (SecurityException e) { throw new CarBackend.CarException("This app isn't allowed to change the media volume"); }
    }

    @Override public void addListener(CarBackend.SettingListener l) { }

    @Override public void removeListener(CarBackend.SettingListener l) { }
}

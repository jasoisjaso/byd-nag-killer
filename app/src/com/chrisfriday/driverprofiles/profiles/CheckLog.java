package com.chrisfriday.driverprofiles.profiles;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The check panel's log, one JSON line per event, in the form {@code tools/validation/apply-validation.py} and {@code tools/car-check.sh} read:
 * "mark", "wire_confirmed", "check_result", "check_detail" and "carplay_check". The line format lives here and only here; the panel says what happened
 * and the {@link Sink} puts the line where it goes. Pure Java.
 */
public final class CheckLog {
    /** Where lines go, and the two facts each line carries. */
    public interface Sink {
        void line(String json);
        /** "yyyy-MM-dd HH:mm:ss", local time. */
        String time();
        /** The car's software version. */
        String software();
    }

    private final Sink sink;

    public CheckLog(Sink sink) { this.sink = sink; }

    public void mark(String setting, String field, ValidationStore.State state, String note, String wireStatus) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("event", "mark");
        m.put("setting", setting);
        m.put("field", field);
        m.put("status", state == null ? "NONE" : state.name());
        m.put("how", "exact");
        m.put("tolerance", 0);
        m.put("note", note == null ? "" : note);
        m.put("software", sink.software());
        String time = sink.time();
        m.put("time", time);
        write(m);
        if (state == ValidationStore.State.VALIDATED && ("ASSUMED".equals(wireStatus) || "SEEN".equals(wireStatus))) {
            Map<String, Object> w = new LinkedHashMap<>();
            w.put("event", "wire_confirmed");
            w.put("setting", setting);
            w.put("field", field);
            w.put("was", wireStatus);
            w.put("time", time);
            write(w);
        }
    }

    /** What a row came to, including held and skipped ones, which leave no mark. */
    public void result(String tag, String outcome, String note) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("event", "check_result");
        m.put("tag", tag);
        m.put("outcome", outcome);
        m.put("note", note);
        m.put("time", sink.time());
        write(m);
    }

    /** What was found on the way (a screenshot's file, the car's own words): {@code found} is copied in as it is. */
    public void detail(String setting, String field, Map<String, Object> found) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("event", "check_detail");
        m.put("setting", setting);
        m.put("field", field);
        m.putAll(found);
        m.put("time", sink.time());
        write(m);
    }

    /** The CarPlay move came to this; the phones are only ever numbered. */
    public void carPlay(String status, String note, String phones) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("event", "carplay_check");
        m.put("status", status);
        m.put("phones", phones);
        m.put("note", note);
        m.put("software", sink.software());
        m.put("time", sink.time());
        write(m);
    }

    private void write(Map<String, Object> line) { sink.line(MiniJson.write(line).replace('\n', ' ')); }
}

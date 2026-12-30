package au.jaso.naglab;

import java.util.List;

/**
 * Phone follows the driver (issue #50): what to ask the car's phone service for when a driver is
 * picked. Pure Java; the car is behind PhoneClient. Route and command names from @chrisfriday's
 * Driver Profiles fork (discussion #58, MIT).
 *
 * The car lists the phones it knows. The driver's phone (kept by its Bluetooth address) becomes
 * the car's favourite, gets connected if it isn't, and any other connected phone is dropped, so
 * the car's Bluetooth (and with it Android Auto) is on the driver's phone even with both phones
 * in the car.
 */
final class PhonePlan {
    private PhonePlan() {
    }

    /** The car's numbers for wireless CarPlay and wireless Android Auto. */
    static final int AIR_CARPLAY = 512, AIR_ANDROID = 1024;

    /** One phone as the car lists it. */
    static final class Phone {
        final String mac, name;
        final boolean online, favourite;
        /** What it runs over the air on the car's screen now: AIR_CARPLAY, AIR_ANDROID, or 0. */
        final int air;
        /** It's really on it. False = air is only on its way up or down: the car lists a phone it's
         *  still calling, connected or not, for 20 s and more (TDAD4D, DC64DU, 30 Dec). */
        final boolean up;
        /** It runs CarPlay or Android Auto over a cable now. */
        final boolean cable;
        /** It has been on wireless CarPlay in this car before, so asking for it is no surprise. */
        final boolean carPlayBefore;
        /** The same for wireless Android Auto. The car only notes it once a phone really was on it,
         *  so an iPhone never has it. */
        final boolean androidAutoBefore;

        Phone(String mac, String name, boolean online, boolean favourite) {
            this(mac, name, online, favourite, 0, false, false, false);
        }

        Phone(String mac, String name, boolean online, boolean favourite, int air, boolean cable, boolean carPlayBefore,
              boolean androidAutoBefore) {
            this(mac, name, online, favourite, air, air != 0, cable, carPlayBefore, androidAutoBefore);
        }

        Phone(String mac, String name, boolean online, boolean favourite, int air, boolean up, boolean cable, boolean carPlayBefore,
              boolean androidAutoBefore) {
            this.air = air;
            this.up = up;
            this.cable = cable;
            this.carPlayBefore = carPlayBefore;
            this.androidAutoBefore = androidAutoBefore;
            this.mac = mac;
            this.name = name == null ? "" : name;
            this.online = online;
            this.favourite = favourite;
        }
    }

    enum Step {
        /** this driver has no phone picked: leave the car's phones alone */
        NONE_SET,
        /** the phone service didn't answer */
        NO_ANSWER,
        /** the car doesn't list the driver's phone (unpaired since?) */
        NOT_LISTED,
        /** already the favourite, connected, and the only phone connected */
        ALREADY,
        /** already the favourite, and the car didn't say who is connected: nothing to ask, and
         *  not known to be on this driver's phone */
        CANT_TELL,
        /** ask the car */
        PREFER
    }

    static final class Plan {
        final Step step;
        final Phone phone;
        final boolean connect, dropOthers;
        /** false: the car didn't say who is connected, so no connect or drop was planned */
        final boolean onlineKnown;

        Plan(Step step, Phone phone, boolean connect, boolean dropOthers) {
            this(step, phone, connect, dropOthers, true);
        }

        Plan(Step step, Phone phone, boolean connect, boolean dropOthers, boolean onlineKnown) {
            this.step = step;
            this.phone = phone;
            this.connect = connect;
            this.dropOthers = dropOthers;
            this.onlineKnown = onlineKnown;
        }

        /** For the event log: no names, no addresses. */
        String words() {
            switch (step) {
                case NONE_SET: return "no phone picked for this driver, left alone";
                case NO_ANSWER: return "the car's phone service didn't answer";
                case NOT_LISTED: return "the car doesn't list this driver's phone (unpaired?)";
                case ALREADY: return "already on this driver's phone";
                case CANT_TELL: return "the car didn't say who is connected, left alone";
                default:
                    if (!onlineKnown) return "favourite only (the car didn't say who is connected)";
                    return "favourite" + (connect ? " + connect" : "") + (dropOthers ? " + take over from the other phone" : "");
            }
        }
    }

    static boolean sameMac(String a, String b) {
        return a != null && b != null && !a.isEmpty() && a.equalsIgnoreCase(b);
    }

    /**
     * @param car         the car's phones, null = no answer
     * @param wantMac     the driver's phone or null
     * @param onlineKnown false: the car listed the phones but couldn't say who is connected, so
     *                    every Phone.online is false and means nothing. Then nothing is moved
     *                    blind (no connect, no drop: a drop cuts the other phone's call); only the
     *                    favourite, which the list does give, is set.
     */
    static Plan plan(List<Phone> car, String wantMac, boolean onlineKnown) {
        if (wantMac == null || wantMac.isEmpty()) return new Plan(Step.NONE_SET, null, false, false);
        if (car == null) return new Plan(Step.NO_ANSWER, null, false, false);
        Phone p = null;
        boolean othersOnline = false;
        for (Phone x : car) {
            if (sameMac(x.mac, wantMac)) p = x;
            else if (x.online) othersOnline = true;
        }
        if (p == null) return new Plan(Step.NOT_LISTED, null, false, false);
        if (!onlineKnown) return new Plan(p.favourite ? Step.CANT_TELL : Step.PREFER, p, false, false, false);
        if (p.online && p.favourite && !othersOnline) return new Plan(Step.ALREADY, p, false, false);
        return new Plan(Step.PREFER, p, !p.online, othersOnline);
    }

    /** After asking, for the event log: which phone the car is on. Can't tell (no answer, or the
     *  car listed the phones but not who is connected) is never a failure. */
    static String outcome(List<Phone> car, String wantMac, boolean onlineKnown) {
        if (car == null) return "the car didn't say";
        if (!onlineKnown) return "the car didn't say who is connected";
        Phone mine = null;
        boolean other = false;
        for (Phone x : car) {
            if (sameMac(x.mac, wantMac)) mine = x;
            else if (x.air != 0 || x.cable) return "the OTHER phone is " + (x.cable ? "on a cable" : air(x));
            else if (x.online) other = true;
        }
        if (mine == null || !mine.online) return "their phone is NOT connected";
        return "their phone is " + (mine.air != 0 ? air(mine) : mine.cable ? "on a cable" : "connected")
                + (other ? ", the other one still on Bluetooth" : "");
    }

    /** "on CarPlay", or "connecting to CarPlay" while it's only on its way. */
    static String air(Phone p) {
        return (p.up ? "on " : "connecting to ") + (p.air == AIR_CARPLAY ? "CarPlay" : "Android Auto");
    }
}

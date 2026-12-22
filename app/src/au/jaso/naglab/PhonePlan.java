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

    /** One phone as the car lists it. */
    static final class Phone {
        final String mac, name;
        final boolean online, favourite;

        Phone(String mac, String name, boolean online, boolean favourite) {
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
        /** ask the car */
        PREFER
    }

    static final class Plan {
        final Step step;
        final Phone phone;
        final boolean connect, dropOthers;

        Plan(Step step, Phone phone, boolean connect, boolean dropOthers) {
            this.step = step;
            this.phone = phone;
            this.connect = connect;
            this.dropOthers = dropOthers;
        }

        /** For the event log: no names, no addresses. */
        String words() {
            switch (step) {
                case NONE_SET: return "no phone picked for this driver, left alone";
                case NO_ANSWER: return "the car's phone service didn't answer";
                case NOT_LISTED: return "the car doesn't list this driver's phone (unpaired?)";
                case ALREADY: return "already on this driver's phone";
                default:
                    return "favourite" + (connect ? " + connect" : "") + (dropOthers ? " + drop the other phone" : "");
            }
        }
    }

    static boolean sameMac(String a, String b) {
        return a != null && b != null && !a.isEmpty() && a.equalsIgnoreCase(b);
    }

    /** @param car the car's phones, null = no answer; @param wantMac the driver's phone or null */
    static Plan plan(List<Phone> car, String wantMac) {
        if (wantMac == null || wantMac.isEmpty()) return new Plan(Step.NONE_SET, null, false, false);
        if (car == null) return new Plan(Step.NO_ANSWER, null, false, false);
        Phone p = null;
        boolean othersOnline = false;
        for (Phone x : car) {
            if (sameMac(x.mac, wantMac)) p = x;
            else if (x.online) othersOnline = true;
        }
        if (p == null) return new Plan(Step.NOT_LISTED, null, false, false);
        if (p.online && p.favourite && !othersOnline) return new Plan(Step.ALREADY, p, false, false);
        return new Plan(Step.PREFER, p, !p.online, othersOnline);
    }

    /** After asking: is the driver's phone the only one on now? null = can't tell (no answer). */
    static Boolean landed(List<Phone> car, String wantMac) {
        if (car == null) return null;
        boolean mine = false, other = false;
        for (Phone x : car) {
            if (!x.online) continue;
            if (sameMac(x.mac, wantMac)) mine = true;
            else other = true;
        }
        return mine && !other;
    }
}

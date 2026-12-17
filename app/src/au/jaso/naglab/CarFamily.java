package au.jaso.naglab;

/**
 * Is this car's software the same family as the Sealion 7 the app is built on? Only then may the app
 * change anything in the car. Every car the app has been confirmed on reports Build.PRODUCT
 * "DX_BYD_AUTO" on Android 11 (API 30): AU Sealion 7 (owner's car), EU Sealion 7 (issue #3), Shark 6
 * (issue #22). Other BYDs run different software where the same command numbers can mean something
 * else, so on them the app only reads. Pure: no Android, unit-tested.
 */
final class CarFamily {
    private CarFamily() {
    }

    static final String PRODUCT = "DX_BYD_AUTO";
    static final int SDK = 30;

    /** Same software family as the Sealion 7 (Build.PRODUCT, Build.VERSION.SDK_INT). */
    static boolean known(String product, int sdk) {
        return sdk == SDK && PRODUCT.equals(product);
    }

    /** Writes are allowed only on the known family AND with the command numbers read from this car's
     *  own ts-framework.jar. The built-in numbers are the owner's AU car's, so they never drive a write
     *  anywhere else. */
    static boolean writesAllowed(boolean numbersFromCar, String product, int sdk) {
        return numbersFromCar && known(product, sdk);
    }

    /** A command that only reads: getX, isX, hasX, queryX. Anything else (setX, resetX, saveX, turnX...)
     *  counts as a write. */
    /** A system service or library name that looks like part of the car (BYD's own, the TS
     *  adapter's, the cluster/dash, QNX), for the car report's Platform lines. */
    static boolean carLike(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(java.util.Locale.ROOT);
        if (n.contains("autofill")) return false;
        return n.contains("byd") || n.startsWith("ts") || n.contains(".ts.") || n.contains("auto")
                || n.contains("vehicle") || n.contains("cluster") || n.contains("instrument") || n.contains("qnx")
                || n.startsWith("car") || n.contains(".car") || n.contains("dilink");
    }

    static boolean isRead(String method) {
        if (method == null) return false;
        for (String p : new String[]{"get", "is", "has", "query"}) {
            if (method.length() > p.length() && method.startsWith(p)
                    && Character.isUpperCase(method.charAt(p.length()))) {
                return true;
            }
        }
        return false;
    }

    /** One line for the car report. */
    static String reportLine(boolean numbersFromCar, String product, int sdk) {
        if (writesAllowed(numbersFromCar, product, sdk)) {
            return "allowed (Sealion 7 family: " + PRODUCT + ", Android 11, numbers read from this car)";
        }
        if (!known(product, sdk)) {
            return "BLOCKED, read only: not the Sealion 7 family (" + product + ", API " + sdk + ")";
        }
        return "BLOCKED, read only: couldn't read this car's command numbers";
    }
}

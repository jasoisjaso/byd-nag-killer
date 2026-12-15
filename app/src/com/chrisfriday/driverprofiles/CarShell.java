package com.chrisfriday.driverprofiles;

import com.chrisfriday.driverprofiles.profiles.Lang;

import java.io.EOFException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The car's shell: commands run as the shell user through the car's own adbd, which the app reaches on the head unit itself (wireless ADB must be on).
 * This is the one place for the app's debugging key, whether the car has let it in, the connection, uploads, and why something failed. What to run, and
 * what the driver should do about a failure, belong to the callers ({@link HelperSetup}, {@link HomeCardAddon}, {@link ShellWrite}). Calls block, so
 * never on the main thread; any number may run side by side. Pure Java, tested on the Mac against a pretend car (CarShellTest).
 *
 * The car lets a key in only after its owner has tapped Allow, and having the key files proves nothing: the app makes them before it first connects. So
 * that is remembered as a marker beside the key, set by every connection that gets through and removed when the car refuses the key or a new one is made.
 *
 * THE INTERFACE: the constructor; {@link #allowed} and {@link #allowForDebug}; {@link #run}, or {@link #ask} and {@link #quiet} for a {@link Session};
 * {@link Failure}; {@link #quote}.
 */
final class CarShell {
    private static final int PORT = 5555;
    private static final String HOST = "127.0.0.1", KEY_NAME = "driverprofiles@sealion7";
    /** How long to connect; to wait for the owner to tap Allow; and for the car to let a known key in for a single command. */
    private static final int CONNECT_MS = 3000, ASK_MS = 90_000, RUN_MS = 5_000;
    /** Base64 per command: a multiple of four, so each piece decodes by itself, and small enough for one "shell:" OPEN. */
    private static final int CHUNK = 1500;
    private static final String PRIVATE = "adbkey", PUBLIC = "adbkey.x509", ALLOWED = "adbkey.accepted";
    /** One key for the whole app: whoever needs it first makes it, and nobody reads it half made. */
    private static final Object keyLock = new Object();

    enum Why { DEBUGGING_OFF, NOT_ALLOWED, NOT_ACCEPTED_IN_TIME, REJECTED, NO_ANSWER, BAD_COPY, OTHER }

    /** Something the shell could not do. */
    static final class Failure extends Exception {
        final Why why;

        Failure(Why why, Throwable cause) {
            super(why + (cause == null || cause.getMessage() == null ? "" : ": " + cause.getMessage()), cause);
            this.why = why;
        }

        /** The reason as words to put in a sentence, from the language file; for anything unforeseen, what the system said. */
        String reason() {
            switch (why) {
                case NO_ANSWER: return Lang.t("shell.noanswer");
                case NOT_ACCEPTED_IN_TIME: return Lang.t("shell.notaccepted");
                case REJECTED: return Lang.t("shell.rejected");
                case BAD_COPY: return Lang.t("shell.badcopy");
                default:
                    String said = getCause() == null ? null : getCause().getMessage();
                    return said == null ? Lang.t("shell.noreason") : said;
            }
        }
    }

    private final File dir;
    private final int port, askMs;
    private final Consumer<String> log;

    /** @param dir where the key lives (the app's files folder) */
    CarShell(File dir, Consumer<String> log) { this(dir, PORT, ASK_MS, log); }

    CarShell(File dir, int port, int askMs, Consumer<String> log) {
        this.dir = dir;
        this.port = port;
        this.askMs = askMs;
        this.log = log;
    }

    /** True while the car has let the app's key in and has not refused it since: only then can {@link #run} work. */
    boolean allowed() { return new File(dir, ALLOWED).isFile(); }

    void allowForDebug() throws Failure {
        try { key(); } catch (Exception e) { throw failure(e); }
        remember();
    }

    /** Run one command without ever offering the key, so nothing pops up on the driver's screen. */
    String run(String command) throws Failure {
        try (Session s = quiet(RUN_MS)) { return s.run(command); }
    }

    /**
     * A connection for something the owner has just asked for on the screen: it offers the key, so the car may ask them to allow it
     * ({@code asking} runs then), and waits for the answer.
     */
    Session ask(Runnable asking) throws Failure { return open(true, askMs, asking); }

    /** A connection that never offers the key, waiting up to {@code waitMs} for the car to let it in. */
    Session quiet(int waitMs) throws Failure { return open(false, waitMs, null); }

    private Session open(boolean offerKey, int waitMs, final Runnable asking) throws Failure {
        try {
            AdbLocal adb = AdbLocal.connect(HOST, port, key(), KEY_NAME, CONNECT_MS, offerKey, waitMs, asking == null ? null : asking::run);
            remember();
            return new Session(adb);
        } catch (AdbLocal.KeyNotTrustedException e) {
            forget();
            throw new Failure(Why.NOT_ALLOWED, e);
        } catch (Exception e) {
            throw failure(e);   // debugging off, no answer and the like say nothing about the key
        }
    }

    /** One open connection. */
    static final class Session implements AutoCloseable {
        private final AdbLocal adb;

        private Session(AdbLocal adb) { this.adb = adb; }

        /** @return what the command printed */
        String run(String command) throws Failure {
            try { return adb.shell(command); }
            catch (IOException e) { throw failure(e); }
        }

        /** How long a command may stay silent before it is given up on (15 s unless said otherwise). */
        void patience(int ms) throws Failure {
            try { adb.patience(ms); }
            catch (IOException e) { throw failure(e); }
        }

        /** Put {@code content} in a file on the car, and check by its SHA-256 that it arrived exactly; a bad copy is removed. */
        void upload(byte[] content, String path) throws Failure {
            for (String command : uploadCommands(content, path)) run(command);
            String said = run("sha256sum " + quote(path) + " 2>/dev/null").trim();
            if (said.startsWith(sha256(content) + " ")) return;
            run("rm -f " + quote(path));
            throw new Failure(Why.BAD_COPY, null);
        }

        @Override public void close() { adb.close(); }
    }

    /** A word of a shell command, whatever is in it. */
    static String quote(String s) { return "'" + s.replace("'", "'\\''") + "'"; }

    /** rm, then the content in pieces appended to {@code path}. */
    static List<String> uploadCommands(byte[] content, String path) {
        String text = Base64.getEncoder().encodeToString(content);
        List<String> commands = new ArrayList<>();
        commands.add("rm -f " + quote(path));
        for (int i = 0; i < text.length(); i += CHUNK)
            commands.add("echo " + text.substring(i, Math.min(text.length(), i + CHUNK)) + " | base64 -d >> " + quote(path));
        return commands;
    }

    private static String sha256(byte[] b) {
        try {
            StringBuilder s = new StringBuilder();
            for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) s.append(String.format(Locale.ROOT, "%02x", x & 0xff));
            return s.toString();
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static Failure failure(Exception e) {
        if (e instanceof ConnectException) return new Failure(Why.DEBUGGING_OFF, e);
        if (e instanceof AdbLocal.NotAcceptedException) return new Failure(Why.NOT_ACCEPTED_IN_TIME, e);
        if (e instanceof AdbLocal.RejectedException) return new Failure(Why.REJECTED, e);
        // silent, or hung up: a hang-up reads as the end of the stream or, if it beat our own write, as a reset or broken pipe
        if (e instanceof AdbLocal.NoAnswerException || e instanceof SocketTimeoutException || e instanceof EOFException || e instanceof SocketException)
            return new Failure(Why.NO_ANSWER, e);
        return new Failure(Why.OTHER, e);
    }

    private AdbLocal.Key key() throws Exception {
        synchronized (keyLock) {
            File priv = new File(dir, PRIVATE), pub = new File(dir, PUBLIC);
            if (priv.isFile() && pub.isFile()) {
                try {
                    return AdbLocal.Key.load(Files.readAllBytes(priv.toPath()), Files.readAllBytes(pub.toPath()));
                } catch (Exception e) {
                    log.accept("stored adb key unreadable, making a new one: " + e);
                }
            } else {
                log.accept("making the app's adb key");
            }
            AdbLocal.Key k = AdbLocal.Key.generate();
            forget();   // the car has not seen this one
            write(priv, k.privateBytes());
            write(pub, k.publicBytes());
            return k;
        }
    }

    /** All of it or nothing: written beside the file, then moved over it. */
    private static void write(File f, byte[] b) throws IOException {
        File beside = new File(f.getPath() + ".new");
        try (FileOutputStream o = new FileOutputStream(beside)) {
            o.write(b);
        }
        if (!beside.renameTo(f)) throw new IOException("couldn't save " + f.getName());
    }

    private void remember() {
        try { new File(dir, ALLOWED).createNewFile(); } catch (IOException ignored) { }   // not remembered: the next connection tries again
    }

    private void forget() { new File(dir, ALLOWED).delete(); }
}

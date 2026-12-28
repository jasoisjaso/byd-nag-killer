package au.jaso.naglab;

import java.util.List;

public class ReleaseNotesTest {
    static int fails;

    static void check(boolean ok, String what) {
        if (ok) return;
        fails++;
        System.out.println("FAIL " + what);
    }

    static String entry(String tag, String html) {
        return "<entry>\n <id>x</id>\n <link rel=\"alternate\" type=\"text/html\" href=\"https://github.com/a/b/releases/tag/" + tag
                + "\"/>\n <title>t</title>\n <content type=\"html\">"
                + html.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;") + "</content>\n</entry>\n";
    }

    static String say(List<ReleaseNotes.Line> l) {
        StringBuilder b = new StringBuilder();
        for (ReleaseNotes.Line x : l) b.append("VHT*".charAt(x.kind)).append(x.text).append('|');
        return b.toString();
    }

    public static void main(String[] a) {
        String html = "<p><strong>How this was tested.</strong> On my car.</p>\n<p><strong>Maps</strong></p>\n<ul>\n"
                + "<li><strong>Times:</strong> at 9:50 &amp; on (<a class=\"issue-link\" href=\"https://x/1\">#103</a>)</li>\n"
                + "<li>\n<p>It&#39;s 5 &lt; 6 with <code>x</code></p>\n</li>\n</ul>\n<h2>Next</h2>\n<p>One<br>two</p><img src=\"p.png\">";
        check(say(ReleaseNotes.lines(html)).equals(
                "THow this was tested. On my car.|HMaps|*Times: at 9:50 & on (#103)|*It's 5 < 6 with x|HNext|TOne|Ttwo|"),
                "GitHub's html as lines: " + say(ReleaseNotes.lines(html)));

        String feed = "<feed>" + entry("v0.10.28-exp1", "<p>e</p>") + entry("v0.10.28", "<p>new</p>") + entry("v0.10.27", "<p>skipped</p>")
                + entry("v0.10.27-exp2", "<p>x2</p>") + entry("v0.10.27-exp1", "<p>x1</p>") + entry("v0.10.26", "<p>had</p>") + "</feed>";
        check(say(ReleaseNotes.since(feed, "0.10.27", "v0.10.28")).equals("Tnew|"), "one release: no version line");
        check(say(ReleaseNotes.since(feed, "0.10.26", "v0.10.28")).equals("V0.10.28|Tnew|V0.10.27|Tskipped|"),
                "a skipped release is in it, the test versions between aren't: " + say(ReleaseNotes.since(feed, "0.10.26", "v0.10.28")));
        check(say(ReleaseNotes.since(feed, "0.10.26", "v0.10.27-exp2")).equals("V0.10.27-exp2|Tx2|V0.10.27-exp1|Tx1|"), "test version to test version: both");
        check(say(ReleaseNotes.of(feed, "0.10.26")).equals("Thad|"), "the version you have");
        check(ReleaseNotes.of(feed, "0.10.27-owner").isEmpty() && ReleaseNotes.since("", "0.1", "v0.2").isEmpty()
                && ReleaseNotes.since(null, "0.1", "v0.2").isEmpty(), "no notes: nothing, not something else's");
        check(ReleaseNotes.unescape("&#x27;&#39;&bogus;&#99999999;&amp;lt;").equals("''&bogus;&#99999999;&lt;"), "odd entities stay as they are");
        // German notes (#103): a "Deutsch" heading starts the German half of a release's notes.
        String both = "<p><strong>Maps</strong></p>\n<ul>\n<li>A map while driving</li>\n</ul>\n<h2>Deutsch</h2>\n"
                + "<p><strong>Karten</strong></p>\n<ul>\n<li>Eine Karte während der Fahrt</li>\n</ul>";
        String de = "<feed>" + entry("v0.10.29", both) + entry("v0.10.28", "<p>only English</p>") + "</feed>";
        boolean[] in = new boolean[1];
        check(say(ReleaseNotes.since(de, "0.10.28", "v0.10.29", "en", in)).equals("HMaps|*A map while driving|") && !in[0],
                "English car: the German half left out: " + say(ReleaseNotes.since(de, "0.10.28", "v0.10.29", "en", in)));
        check(say(ReleaseNotes.since(de, "0.10.28", "v0.10.29")).equals("HMaps|*A map while driving|"), "old call = English");
        check(say(ReleaseNotes.since(de, "0.10.28", "v0.10.29", "de", in)).equals("HKarten|*Eine Karte während der Fahrt|") && in[0],
                "German car: only the German half: " + say(ReleaseNotes.since(de, "0.10.28", "v0.10.29", "de", in)));
        check(say(ReleaseNotes.since(de, "0.10.27", "v0.10.29", "de", in)).equals("V0.10.29|HKarten|*Eine Karte während der Fahrt|V0.10.28|Tonly English|") && !in[0],
                "one release without German: it comes in English and the box says so: " + say(ReleaseNotes.since(de, "0.10.27", "v0.10.29", "de", in)));
        check(say(ReleaseNotes.since(de, "0.10.28", "v0.10.29", "fr", in)).equals("HMaps|*A map while driving|") && !in[0],
                "French car: English, not German");
        check(say(ReleaseNotes.of(de, "0.10.29", "de", in)).equals("HKarten|*Eine Karte während der Fahrt|") && in[0], "what's new, German");
        String onlyDe = "<feed>" + entry("v0.10.30", "<h2>Deutsch</h2><p>nur deutsch</p>") + "</feed>";
        check(say(ReleaseNotes.since(onlyDe, "0.10.29", "v0.10.30", "en", in)).equals("Tnur deutsch|"),
                "no English half: the German one rather than nothing");
        System.out.println(fails == 0 ? "ReleaseNotesTest: all passed" : "ReleaseNotesTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}

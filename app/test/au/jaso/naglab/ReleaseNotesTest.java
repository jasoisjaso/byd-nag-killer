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
        System.out.println(fails == 0 ? "ReleaseNotesTest: all passed" : "ReleaseNotesTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}

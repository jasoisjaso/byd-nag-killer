package au.jaso.naglab;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a release changed, read out of the release feed the update check has already downloaded
 * (GitHub's releases.atom carries every release's notes): nothing more goes online for it. The
 * notes come out as plain lines; links, pictures and code formatting are dropped. No Android here.
 */
final class ReleaseNotes {
    private ReleaseNotes() {
    }

    static final int VERSION = 0, HEADING = 1, TEXT = 2, BULLET = 3;

    static final class Line {
        final int kind;
        final String text;

        Line(int kind, String text) {
            this.kind = kind;
            this.text = text;
        }
    }

    private static final Pattern ENTRY = Pattern.compile("<entry>(.*?)</entry>", Pattern.DOTALL),
            TAG = Pattern.compile("/releases/tag/([A-Za-z0-9._-]+)[\"']"),
            CONTENT = Pattern.compile("<content\\b[^>]*>(.*?)</content>", Pattern.DOTALL),
            BLOCK = Pattern.compile("<(/?)(p|li|h[1-6]|ul|ol|br|pre|blockquote|div|table|tr|hr)\\b[^>]*>", Pattern.CASE_INSENSITIVE),
            ALL_BOLD = Pattern.compile("\\s*<strong>(?:(?!</?strong>).)*</strong>\\s*:?\\s*", Pattern.DOTALL),
            ENTITY = Pattern.compile("&(#x?[0-9A-Fa-f]{1,6}|[a-zA-Z]{2,8});");

    /**
     * What's in `to` for a car on `installed`, newest first: that release's notes and those of any
     * release skipped on the way, each under its version when there's more than one. Test
     * versions in between only count for someone being offered a test version: a full release's
     * notes cover its own. Empty when the feed has no notes for `to`.
     */
    static List<Line> since(String feed, String installed, String to) {
        List<String[]> found = new ArrayList<>();   // {tag, html}
        boolean test = Version.isPrerelease(to), has = false;
        if (feed == null) return new ArrayList<>();
        for (Matcher e = ENTRY.matcher(feed); e.find(); ) {
            Matcher t = TAG.matcher(e.group(1)), c = CONTENT.matcher(e.group(1));
            if (!t.find() || !c.find()) continue;
            String tag = t.group(1);
            boolean wanted = tag.equals(to) || Version.compare(tag, installed) > 0 && Version.compare(tag, to) < 0
                    && (test || !Version.isPrerelease(tag));
            if (!wanted) continue;
            has |= tag.equals(to);
            found.add(new String[]{tag, unescape(c.group(1))});
        }
        List<Line> out = new ArrayList<>();
        if (!has) return out;
        Collections.sort(found, (a, b) -> Version.compare(b[0], a[0]));
        for (String[] f : found) {
            List<Line> lines = lines(f[1]);
            if (lines.isEmpty()) continue;
            if (found.size() > 1) out.add(new Line(VERSION, f[0].startsWith("v") ? f[0].substring(1) : f[0]));
            out.addAll(lines);
        }
        return out;
    }

    /** The notes of one version ("0.10.27" or "v0.10.27"). */
    static List<Line> of(String feed, String version) {
        String tag = version.startsWith("v") ? version : "v" + version;
        return since(feed, tag, tag);
    }

    /** GitHub's HTML as lines: a paragraph that is all bold is a heading, like a real one. */
    static List<Line> lines(String html) {
        List<Line> out = new ArrayList<>();
        int kind = TEXT, at = 0;
        for (Matcher m = BLOCK.matcher(html); ; ) {
            boolean more = m.find();
            add(out, kind, html.substring(at, more ? m.start() : html.length()));
            if (!more) return out;
            at = m.end();
            String name = m.group(2).toLowerCase(java.util.Locale.ROOT);
            boolean open = m.group(1).isEmpty();
            if (name.equals("li")) kind = open ? BULLET : TEXT;
            else if (name.charAt(0) == 'h' && !name.equals("hr")) kind = open ? HEADING : TEXT;
            else if (name.equals("br") || name.equals("p") && open && kind == BULLET) continue;
            else kind = TEXT;
        }
    }

    private static void add(List<Line> out, int kind, String html) {
        String s = unescape(html.replaceAll("<[^>]*>", "")).replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return;
        out.add(new Line(kind == TEXT && ALL_BOLD.matcher(html).matches() ? HEADING : kind, s));
    }

    static String unescape(String s) {
        Matcher m = ENTITY.matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) m.appendReplacement(b, Matcher.quoteReplacement(entity(m.group(1), m.group())));
        return m.appendTail(b).toString();
    }

    private static String entity(String e, String as) {
        switch (e) {
            case "amp": return "&";
            case "lt": return "<";
            case "gt": return ">";
            case "quot": return "\"";
            case "apos": return "'";
            case "nbsp": return "\u00A0";
            default:
        }
        if (e.charAt(0) != '#') return as;
        try {
            int c = e.charAt(1) == 'x' ? Integer.parseInt(e.substring(2), 16) : Integer.parseInt(e.substring(1));
            return Character.isValidCodePoint(c) ? new String(Character.toChars(c)) : as;
        } catch (NumberFormatException x) {
            return as;
        }
    }
}

package au.jaso.naglab;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/** Backup by code (#106): what goes up comes back only with the right code, the collector's
 *  id can't open it, and a code typed the way people type works. */
public class BackupCodeTest {
    static int fails = 0;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "PASS " : "FAIL ") + what);
        if (!ok) fails++;
    }

    static boolean refused(byte[] blob, String code) {
        try {
            BackupCode.unlock(blob, code);
            return false;
        } catch (GeneralSecurityException e) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // BackupOnline is Android code; its pref names, copied (a change there must change these)
    static final String BackupOnline_KEY_CODE = "backup_online_code", BackupOnline_KEY_UNTIL = "backup_online_until";

    public static void main(String[] args) throws Exception {
        Random r = new Random(7);
        String code = BackupCode.newCode(r);
        check(code.length() == 16, "a code is 16 letters (" + code + ")");
        boolean onlyLetters = true;
        for (char ch : code.toCharArray()) if (BackupCode.LETTERS.indexOf(ch) < 0) onlyLetters = false;
        check(onlyLetters, "only letters that can't be misread");
        Set<String> many = new HashSet<>();
        for (int i = 0; i < 2000; i++) many.add(BackupCode.newCode());
        check(many.size() == 2000, "2000 new codes are all different");

        String shown = BackupCode.shown(code);
        check(shown.matches("[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}"), "shown in four groups (" + shown + ")");
        check(code.equals(BackupCode.clean(shown)), "the shown code reads back");
        check(code.equals(BackupCode.clean(" " + shown.toLowerCase().replace("-", " ") + " ")), "typed in lower case with spaces");
        check(code.equals(BackupCode.clean(code.substring(0, 8) + "\u2013" + code.substring(8))), "a long dash from a phone's notes");
        check(BackupCode.clean(code.substring(1)) == null, "15 letters is not a code");
        check(BackupCode.clean(code + "A") == null, "17 letters is not a code");
        check(BackupCode.clean("O" + code.substring(1)) == null, "a letter outside the alphabet is refused");
        check(BackupCode.clean(null) == null, "nothing typed is not a code");

        String id = BackupCode.id(code);
        check(id.matches("[0-9a-f]{32}"), "the id is 32 hex characters, what the collector wants");
        check(id.equals(BackupCode.id(code)), "the same code always gives the same id");
        check(!id.equals(BackupCode.id(BackupCode.newCode(r))), "another code gives another id");
        check(!id.toUpperCase().contains(code), "the id doesn't carry the code");

        StringBuilder sb = new StringBuilder("nag-killer-settings 1\napp\t0.10.28\n");
        for (int i = 0; i < 1500; i++) sb.append("pref\tnaglab\ti\tk").append(i).append('\t').append(i * 7).append('\n');
        sb.append("end\n");
        byte[] plain = sb.toString().getBytes(StandardCharsets.UTF_8);
        byte[] blob = BackupCode.lock(plain, code);
        check(Arrays.equals(plain, BackupCode.unlock(blob, code)), "locked then unlocked with the code: the same bytes");
        check(blob.length < plain.length / 2, "it is packed on the way (" + plain.length + " -> " + blob.length + " bytes)");
        check(!new String(blob, StandardCharsets.ISO_8859_1).contains("nag-killer-settings"), "nothing readable in what goes up");
        check(!Arrays.equals(blob, BackupCode.lock(plain, code)), "locking twice never gives the same bytes (fresh nonce)");

        check(refused(blob, BackupCode.newCode(r)), "another code can't open it");
        check(refused(blob, id), "the collector's id can't open it");
        byte[] bent = blob.clone();
        bent[bent.length / 2] ^= 1;
        check(refused(bent, code), "one bit changed on the way: refused, not half put back");
        check(refused(Arrays.copyOf(blob, blob.length - 1), code), "cut short: refused");
        check(refused("{\"ok\":false}".getBytes(StandardCharsets.UTF_8), code), "something that isn't a backup: refused");

        String json = BackupCode.uploadJson(code, blob);
        check(json.startsWith("{\"id\":\"" + id + "\",\"data\":\""), "upload names the id and the data");
        String reply = "{\"ok\":true,\"data\":\"" + json.substring(json.indexOf("\"data\":\"") + 8, json.length() - 2)
                + "\",\"created\":\"2026-12-29T00:00:00.000Z\"}";
        check(Arrays.equals(blob, BackupCode.dataFrom(reply)), "the collector's answer gives the same blob back");
        check(BackupCode.dataFrom("{\"ok\":false,\"error\":\"no such backup\"}") == null, "no data in a refusal");
        check(BackupCode.dataFrom(null) == null, "no answer, no data");
        check(BackupCode.dataFrom("{\"data\":\"!!!\"}") == null, "data that isn't base64: none");

        check(SettingsFile.skipKey(BackupOnline_KEY_CODE) && SettingsFile.skipKey(BackupOnline_KEY_UNTIL),
                "the last online code isn't put inside the next backup");

        System.out.println(fails == 0 ? "BackupCodeTest: all passed" : "BackupCodeTest: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}

package net.openaiways.aiwaysapp;

import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.text.SimpleDateFormat;

/**
 * AICHI-BLE-Protokoll V1 (verifiziert am echten Fahrzeug):
 *  - A001-Auth (RSA-Signatur, Login-Key), Session-Key aus 'rk'.
 *  - B001-Steuerbefehle (Session-Key), body {"type":"N"}.
 */
public final class Protocol {

    public static final String BTKEY_ID = "OPENAIWAYS";

    /** Klima-Typen (TBox-Switch, im selben Handler wie B001). */
    public static final String CLIMATE_ON  = "9";
    public static final String CLIMATE_OFF = "10";

    /** Anzeige-Reihenfolge + type-Codes (rc/v1 FunctionRequestMessage). */
    public static final Map<String, String> COMMANDS = new LinkedHashMap<>();
    static {
        COMMANDS.put("Entriegeln",           "1");   // DoorUnlock
        COMMANDS.put("Verriegeln",           "2");   // DoorLock
        COMMANDS.put("Kofferraum",           "8");   // TrunkUnlock
        COMMANDS.put("Fenster hoch",         "3");   // WindowRaise
        COMMANDS.put("Fenster runter",       "4");   // WindowFall
        COMMANDS.put("Schiebedach kippen",   "5");   // LiftUpSkylight
        COMMANDS.put("Schiebedach zu",       "7");   // DropSkylight
        COMMANDS.put("Blinker",              "12");  // Flash
        COMMANDS.put("Hupe",                 "11");  // Whistle
    }

    /** Baut das param-JSON fuer Klima mit Zieltemperatur (x10, z.B. 215 = 21.5 C). */
    public static String climateParam(int tempTimesTen) {
        return "{\"temp\":\"" + tempTimesTen + "\"}";
    }

    /** Klima-param mit Temperatur (x10) + Geblaesestufe (windVolume). */
    public static String climateParam(int tempTimesTen, int fan) {
        return "{\"temp\":\"" + tempTimesTen + "\",\"windVolume\":\"" + fan + "\"}";
    }

    // --- Befehls-Typen (B001), bestaetigt am Fahrzeug ---
    public static final String UNLOCK="1", LOCK="2", WINDOW_UP="3", WINDOW_DOWN="4",
            SUNROOF_TILT="5", SUNROOF_CLOSE="7", TRUNK="8", HORN="11", FLASH="12";
    // CLIMATE_ON ("9") / CLIMATE_OFF ("10") sind oben definiert.

    private static String newTid() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static String newDate() {
        return new SimpleDateFormat("yyMMddHHmmssSSS", Locale.US).format(new Date());
    }

    /** A001-Frame (Login-Key-verschluesselt, RSA-signiert). */
    public static byte[] buildA001() throws Exception {
        String tid = newTid(), date = newDate();
        String body = "{\"userType\":\"" + BTKEY_ID + "\",\"btkeyId\":\"" + BTKEY_ID + "\"}";
        String checkSrc = body + " " + new String(Crypto.AES_LOGIN_KEY, "UTF-8") + " " + tid;
        byte[] sig = Crypto.rsaSign(Crypto.md5HexLower(checkSrc).getBytes("UTF-8"));
        String header = "AT A001 1.0 " + tid + " " + date;
        String origin = header + " " + body + " " + Crypto.toHex(sig, true);
        byte[] ct = Crypto.aesEncrypt(origin.getBytes("UTF-8"), Crypto.AES_LOGIN_KEY);
        return Crypto.concat(Crypto.le4(ct.length), ct);
    }

    /** Aus der A001-Antwort den Session-Key ziehen. null wenn resCode != 0. */
    public static byte[] sessionKeyFromResponse(byte[] raw) throws Exception {
        String txt = decryptV1(raw, Crypto.AES_LOGIN_KEY);
        if (txt == null) return null;
        if (!"0".equals(extractJson(txt, "resCode"))) return null;
        String rkHex = extractJson(txt, "rk");
        if (rkHex == null) return null;
        return Crypto.rsaDecrypt(Crypto.fromHex(rkHex));    // 16-Byte Session-Key
    }

    /** B001-Steuerbefehl (Session-Key-verschluesselt). */
    public static byte[] buildCommand(byte[] sessionKey, String typeStr) throws Exception {
        return buildCommand(sessionKey, typeStr, null);
    }

    /** B001-Steuerbefehl mit optionalem param-Objekt (z.B. Klima-Temperatur). */
    public static byte[] buildCommand(byte[] sessionKey, String typeStr, String paramJson) throws Exception {
        String tid = newTid(), date = newDate();
        String body = paramJson == null
                ? "{\"type\":\"" + typeStr + "\"}"
                : "{\"type\":\"" + typeStr + "\",\"param\":" + paramJson + "}";
        String checkSrc = body + " " + new String(sessionKey, "UTF-8") + " " + tid;
        String check = Crypto.md5HexUpper(checkSrc);        // FunctionRequestMessage: sign_g = MD5
        String header = "AT B001 1.0 " + tid + " " + date;
        String origin = header + " " + body + " " + check;
        byte[] ct = Crypto.aesEncrypt(origin.getBytes("UTF-8"), sessionKey);
        return Crypto.concat(Crypto.le4(ct.length), ct);
    }

    /** resCode aus einer V1-Antwort (mit gegebenem Key). null wenn nicht dekodierbar. */
    public static String responseResCode(byte[] raw, byte[] key) {
        try {
            String txt = decryptV1(raw, key);
            return txt == null ? null : extractJson(txt, "resCode");
        } catch (Exception e) {
            return null;
        }
    }

    /** Vollstaendiges V1-Frame im Puffer? (LE-Laenge + so viele ct-Bytes) */
    public static boolean isComplete(byte[] buf, int len) {
        if (len < 4) return false;
        int need = Crypto.le4ToInt(buf, 0);
        return need > 0 && need <= 65536 && len - 4 >= need;
    }

    private static String decryptV1(byte[] raw, byte[] key) throws Exception {
        if (raw.length < 4) return null;
        int need = Crypto.le4ToInt(raw, 0);
        if (need <= 0 || 4 + need > raw.length) need = raw.length - 4;
        byte[] ct = Arrays.copyOfRange(raw, 4, 4 + need);
        return new String(Crypto.aesDecrypt(ct, key), "UTF-8");
    }

    /** Extrahiert den String-Wert zu "key" aus (auch huebsch formatiertem) JSON. */
    static String extractJson(String text, String key) {
        int i = text.indexOf("\"" + key + "\"");
        if (i < 0) return null;
        int colon = text.indexOf(':', i + key.length() + 2);
        if (colon < 0) return null;
        int q1 = text.indexOf('"', colon + 1);
        if (q1 < 0) return null;
        int q2 = text.indexOf('"', q1 + 1);
        if (q2 < 0) return null;
        return text.substring(q1 + 1, q2);
    }

    private Protocol() {}
}

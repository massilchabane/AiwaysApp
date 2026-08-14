package net.openaiways.aiwaysapp;

import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.spec.RSAPrivateCrtKeySpec;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AICHI-BLE-Krypto (byte-genau zum verifizierten Python-Client):
 *  - AES-128-CBC/PKCS5 (Login-Key ODER Session-Key), fester IV.
 *  - RSA-1024 PKCS#1 v1.5: privat signieren (A001) + privat entschluesseln (rk -> Session-Key).
 *  - MD5. Little-Endian 4-Byte-Laengenpraefix (V1-Wire).
 *
 * Der eingebettete RSA-Key ist der gemeinsame Community-Key (OPENAIWAYS).
 */
public final class Crypto {

    public static final byte[] AES_LOGIN_KEY = "1234567890123456".getBytes();
    public static final byte[] AES_IV        = "0123456789ABCDEF".getBytes();

    // --- Community-RSA-Key (OPENAIWAYS), CRT-Parameter ---
    static final BigInteger N = new BigInteger("114406804512639163180221042540257615580849433092153738013603194033311159378948505423716361760066458183239804506959729899511760301345650727335668620227899362292353896865228705704534807001589498137580051899538395876345574244270567011918866951692770320685339346452401590847388591658350040412232885554203383899941");
    static final BigInteger E = new BigInteger("65537");
    static final BigInteger D = new BigInteger("19120462179027675272181532248095604978211450640986921776446828268716253851681080609517758065795015281154547488666400988591975686721072255619078969091599882212280036499411193830796796389319611423868302877465188014236002261710305525464229101472095487460567754654095507466327684457558077015490709783656566412161");
    static final BigInteger P = new BigInteger("11281709844282734153221985805471832245196052567296933619299956728398569190094751943347025318104936466954309271965702536408889109857858606758808652486603717");
    static final BigInteger Q = new BigInteger("10140910029752045231740384330209859565195151426382899122701744010620127717351536577341253161887829286074534670091426170775274034878676677834305899624315873");
    static final BigInteger DP = new BigInteger("1196046813221179439043385528425443496644981815426081370628745584157243369894537993841267252242139532972191904139916401772570632395324802779501693966414737");
    static final BigInteger DQ = new BigInteger("6160490272891926344069455747724875091461534152289277244489746773499231652515628206260392024875110965812982724573141128478202925837690992486949673951247201");
    static final BigInteger QINV = new BigInteger("7678220543782245876349832628940014417610001791770136220867795342196349894948503961241902970472842445530653702487326982695440504241361771318502840315233707");

    private static PrivateKey privKey;

    private static PrivateKey priv() throws Exception {
        if (privKey == null) {
            RSAPrivateCrtKeySpec spec = new RSAPrivateCrtKeySpec(N, E, D, P, Q, DP, DQ, QINV);
            privKey = KeyFactory.getInstance("RSA").generatePrivate(spec);
        }
        return privKey;
    }

    // --- AES-128-CBC/PKCS5, fester IV ---
    public static byte[] aesEncrypt(byte[] data, byte[] key) throws Exception {
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(AES_IV));
        return c.doFinal(data);
    }

    public static byte[] aesDecrypt(byte[] ct, byte[] key) throws Exception {
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(AES_IV));
        return c.doFinal(ct);
    }

    // --- RSA PKCS#1 v1.5: privat verschluesseln (= signieren, wie App sign_h) ---
    public static byte[] rsaSign(byte[] msg) throws Exception {
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, priv());
        return c.doFinal(msg);
    }

    // --- RSA PKCS#1 v1.5: privat entschluesseln (rk der A001-Antwort -> Session-Key) ---
    public static byte[] rsaDecrypt(byte[] ct) throws Exception {
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.DECRYPT_MODE, priv());
        return c.doFinal(ct);
    }

    // --- MD5 ---
    public static byte[] md5(byte[] data) throws Exception {
        return MessageDigest.getInstance("MD5").digest(data);
    }

    public static String md5HexLower(String s) throws Exception {
        return toHex(md5(s.getBytes("UTF-8")), false);
    }

    public static String md5HexUpper(String s) throws Exception {
        return toHex(md5(s.getBytes("UTF-8")), true);
    }

    // --- Hex ---
    private static final char[] HEX_U = "0123456789ABCDEF".toCharArray();
    private static final char[] HEX_L = "0123456789abcdef".toCharArray();

    public static String toHex(byte[] b, boolean upper) {
        char[] tab = upper ? HEX_U : HEX_L;
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(tab[(x >> 4) & 0xF]).append(tab[x & 0xF]);
        }
        return sb.toString();
    }

    public static byte[] fromHex(String s) {
        int n = s.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    // --- 4-Byte Little-Endian Laengenpraefix (V1-Wire) ---
    public static byte[] le4(int n) {
        return new byte[]{ (byte) (n & 0xFF), (byte) ((n >> 8) & 0xFF),
                           (byte) ((n >> 16) & 0xFF), (byte) ((n >> 24) & 0xFF) };
    }

    public static int le4ToInt(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8)
             | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    public static byte[] concat(byte[] a, byte[] c) {
        byte[] out = new byte[a.length + c.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(c, 0, out, a.length, c.length);
        return out;
    }

    private Crypto() {}
}

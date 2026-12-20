package net.openaiways.aiwaysapp;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Date;
import java.util.Deque;
import java.util.Locale;
import java.util.UUID;

/**
 * Labo / Sonde AUTONOME : envoie des trames arbitraires (B001 type N, ou trames
 * brutes C002/C003/A003/A007…) et affiche la réponse déchiffrée COMPLÈTE.
 * Moteur BLE interne (scan AICHI_* -> A001 -> trame -> réponse). Réutilise Crypto.
 */
@SuppressLint("MissingPermission")
public class LaboActivity extends Activity {

    private static final String BTKEY_ID = "OPENAIWAYS";
    private static final UUID WRITE_UUID  = UUID.fromString("00002b70-0000-1000-8000-00805f9b34fb");
    private static final UUID NOTIFY_UUID = UUID.fromString("00002b71-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD        = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final int CHUNK = 20;

    private static final int BG = Color.parseColor("#0B0E14");
    private static final int CARD = Color.parseColor("#1A2130");
    private static final int HI = Color.parseColor("#F2F5FA");
    private static final int MID = Color.parseColor("#9AA6B8");
    private static final int ACCENT = Color.parseColor("#3B82F6");
    private static final int TEAL = Color.parseColor("#14B8A6");
    private static final int AMBER = Color.parseColor("#F59E0B");

    private final Handler ui = new Handler(Looper.getMainLooper());
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private ScanCallback scanCb;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeChar, notifyChar;

    private enum St { IDLE, SCAN, CONN, AUTH, CMD }
    private St state = St.IDLE;
    private byte[] sessionKey;
    private final ByteArrayOutputStream rx = new ByteArrayOutputStream();
    private final Deque<byte[]> wq = new ArrayDeque<>();
    private boolean finished, busy;
    private String pLabel, pFrameBody; // body de la trame applicative (après A001)

    private TextView log;
    private ScrollView logScroll;
    private EditText typeIn, paramIn, clsIn, bodyIn;
    private int checkMode = 0;
    private Button checkBtn;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    @Override protected void onCreate(Bundle s) {
        super.onCreate(s);
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm != null ? bm.getAdapter() : null;
        if (Build.VERSION.SDK_INT >= 21) getWindow().setStatusBarColor(BG);
        setContentView(buildUi());
        requestPerms();
        append("Prêt. Bluetooth activé, près de la voiture.");
        append("Chaque envoi = scan AICHI_* → A001 → trame → réponse.\n");
    }

    // ======================= UI =======================
    private View buildUi() {
        ScrollView sc = new ScrollView(this); sc.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16); root.setPadding(p, dp(20), p, dp(20)); sc.addView(root);

        root.addView(title("🧪 Labo — Sonde"));
        root.addView(subtitle("Teste les types B001 inconnus + trames brutes. Copie le journal et envoie-le."));

        root.addView(header("Commande B001  {\"type\":\"N\"}"));
        LinearLayout c1 = card();
        typeIn = input("Type (ex: 6, 13, 14, 15, 16, 17)", InputType.TYPE_CLASS_NUMBER);
        c1.addView(typeIn);
        paramIn = input("param JSON optionnel, ex: {\"windVolume\":\"3\"}", InputType.TYPE_CLASS_TEXT);
        c1.addView(paramIn);
        c1.addView(btn("Envoyer B001", ACCENT, new Runnable() { public void run() { sendB001(); } }));
        LinearLayout q = roww();
        for (final String t : new String[]{"6","13","14","15","16","17"})
            q.addView(small("type " + t, TEAL, new Runnable() { public void run() {
                typeIn.setText(t); paramIn.setText(""); sendB001(); } }), flex());
        c1.addView(q);
        root.addView(c1);

        root.addView(header("Trame brute  AT <classe> 1.0 … <body>"));
        LinearLayout c2 = card();
        clsIn = input("Classe (ex: C003, C002, A003, A007)", InputType.TYPE_CLASS_TEXT);
        clsIn.setText("C003"); c2.addView(clsIn);
        bodyIn = input("body JSON (ex: {} ou {\"data\":{...}})", InputType.TYPE_CLASS_TEXT);
        bodyIn.setText("{}"); c2.addView(bodyIn);
        checkBtn = btn("check: MD5 maj", AMBER, new Runnable() { public void run() { cycleCheck(); } });
        c2.addView(checkBtn);
        c2.addView(btn("Envoyer trame brute", ACCENT, new Runnable() { public void run() { sendRaw(); } }));
        LinearLayout q2 = roww();
        q2.addView(small("Statut C003", TEAL, new Runnable() { public void run() {
            clsIn.setText("C003"); bodyIn.setText("{}"); sendRaw(); } }), flex());
        q2.addView(small("Télém. A003", TEAL, new Runnable() { public void run() {
            clsIn.setText("A003"); bodyIn.setText("{}"); sendRaw(); } }), flex());
        q2.addView(small("GDPR A007", TEAL, new Runnable() { public void run() {
            clsIn.setText("A007"); bodyIn.setText("{}"); sendRaw(); } }), flex());
        c2.addView(q2);
        root.addView(c2);

        root.addView(header("Journal"));
        LinearLayout c3 = card();
        logScroll = new ScrollView(this);
        logScroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(280)));
        log = new TextView(this); log.setTextColor(HI); log.setTextSize(12);
        log.setTypeface(Typeface.MONOSPACE); log.setTextIsSelectable(true);
        logScroll.addView(log); c3.addView(logScroll);
        LinearLayout lr = roww();
        lr.addView(small("Copier le journal", ACCENT, new Runnable() { public void run() { copyLog(); } }), flex());
        lr.addView(small("Effacer", MID, new Runnable() { public void run() { log.setText(""); } }), flex());
        c3.addView(lr);
        root.addView(c3);
        return sc;
    }

    // ======================= Actions =======================
    private void sendB001() {
        String t = typeIn.getText().toString().trim();
        if (t.isEmpty()) { toast("Entre un type"); return; }
        String param = paramIn.getText().toString().trim();
        String body = param.isEmpty()
                ? "{\"type\":\"" + t + "\"}"
                : "{\"type\":\"" + t + "\",\"param\":" + param + "}";
        String label = "B001 type=" + t + (param.isEmpty() ? "" : " param=" + param);
        startSend(label, "B001", body, 0);
    }

    private void sendRaw() {
        String cls = clsIn.getText().toString().trim();
        String body = bodyIn.getText().toString().trim();
        if (cls.isEmpty()) { toast("Entre une classe"); return; }
        if (body.isEmpty()) body = "{}";
        startSend(cls + " " + body + " [" + checkName() + "]", cls, body, checkMode);
    }

    private void cycleCheck() { checkMode = (checkMode + 1) % 3; checkBtn.setText("check: " + checkName()); }
    private String checkName() { return checkMode == 0 ? "MD5 maj" : checkMode == 1 ? "MD5 min" : "aucun"; }

    private void copyLog() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("labo", log.getText().toString()));
        toast("Journal copié");
    }

    // ======================= Moteur BLE =======================
    private void startSend(String label, String cls, String body, int check) {
        if (busy) { toast("Occupé…"); return; }
        if (adapter == null || !adapter.isEnabled()) { append("✕ Bluetooth éteint."); return; }
        if (!hasPerms()) { requestPerms(); return; }
        busy = true; finished = false; sessionKey = null; rx.reset(); wq.clear();
        pLabel = label;
        try { pFrameBody = buildFrame(cls, body, check); } catch (Exception e) { pFrameBody = null; }
        append("\n▶ " + ts() + "  " + label);
        state = St.SCAN; startScan();
        ui.postDelayed(new Runnable() { public void run() { finish(false, "Timeout — pas de voiture / pas de réponse."); } }, 25000);
    }

    // On stocke le body clair; la vraie construction (avec session key) se fait après A001.
    private String[] frameParts; // [cls, body, checkMode]
    private String buildFrame(String cls, String body, int check) {
        frameParts = new String[]{ cls, body, String.valueOf(check) };
        return body;
    }

    private void startScan() {
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { finish(false, "Scanner BLE indisponible."); return; }
        status("Recherche AICHI_* …");
        scanCb = new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult r) {
                BluetoothDevice d = r.getDevice();
                String n = name(d, r);
                if (n != null && n.startsWith("AICHI")) {
                    status("Trouvé: " + n); stopScan(); connect(d);
                }
            }
            @Override public void onScanFailed(int e) { finish(false, "Scan erreur " + e); }
        };
        scanner.startScan(scanCb);
    }
    private String name(BluetoothDevice d, ScanResult r) {
        try {
            if (r.getScanRecord() != null && r.getScanRecord().getDeviceName() != null)
                return r.getScanRecord().getDeviceName();
            return d.getName();
        } catch (Exception e) { return null; }
    }
    private void stopScan() { try { if (scanner != null && scanCb != null) scanner.stopScan(scanCb); } catch (Exception ignored) {} scanCb = null; }

    private void connect(BluetoothDevice d) { state = St.CONN; gatt = d.connectGatt(this, false, cb); }

    private final BluetoothGattCallback cb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int s, int ns) {
            if (ns == BluetoothGatt.STATE_CONNECTED) { status("Connecté — services…"); g.discoverServices(); }
            else if (ns == BluetoothGatt.STATE_DISCONNECTED) { if (!finished) finish(false, "Déconnecté."); }
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int s) {
            for (BluetoothGattService svc : g.getServices())
                for (BluetoothGattCharacteristic ch : svc.getCharacteristics()) {
                    if (ch.getUuid().equals(WRITE_UUID)) writeChar = ch;
                    if (ch.getUuid().equals(NOTIFY_UUID)) notifyChar = ch;
                }
            if (writeChar == null || notifyChar == null) { finish(false, "Characteristics introuvables."); return; }
            g.setCharacteristicNotification(notifyChar, true);
            BluetoothGattDescriptor d = notifyChar.getDescriptor(CCCD);
            if (d != null) { d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); g.writeDescriptor(d); }
            else startAuth();
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int s) { startAuth(); }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic ch, int s) { drain(); }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
            if (!ch.getUuid().equals(NOTIFY_UUID)) return;
            byte[] v = ch.getValue(); if (v != null) rx.write(v, 0, v.length);
            byte[] buf = rx.toByteArray();
            if (buf.length >= 4) {
                int need = Crypto.le4ToInt(buf, 0);
                if (need > 0 && need <= 65536 && buf.length - 4 >= need) onFrame(buf);
            }
        }
    };

    private void startAuth() {
        try { state = St.AUTH; rx.reset(); status("Authentification A001 …"); enqueue(buildA001()); }
        catch (Exception e) { finish(false, "A001 erreur: " + e.getMessage()); }
    }

    private void onFrame(byte[] frame) {
        try {
            if (state == St.AUTH) {
                byte[] sk = sessionFromA001(frame);
                if (sk == null) { finish(false, "A001 refusé (clé ?)."); return; }
                sessionKey = sk; state = St.CMD; rx.reset();
                status("Envoi: " + pLabel + " …");
                enqueue(buildAppFrame());
            } else if (state == St.CMD) {
                String full = decrypt(frame, sessionKey);
                finish(full != null, full != null ? "◀ " + full : "réponse illisible (" + frame.length + " o)");
            }
        } catch (Exception e) { finish(false, "Erreur: " + e.getMessage()); }
    }

    private void enqueue(byte[] f) {
        for (int i = 0; i < f.length; i += CHUNK) {
            int end = Math.min(i + CHUNK, f.length);
            wq.add(Arrays.copyOfRange(f, i, end));
        }
        drain();
    }
    private void drain() {
        byte[] c = wq.poll();
        if (c == null || gatt == null || writeChar == null) return;
        writeChar.setValue(c);
        writeChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        gatt.writeCharacteristic(writeChar);
    }

    private void finish(final boolean ok, final String detail) {
        if (finished) return; finished = true; busy = false;
        ui.removeCallbacksAndMessages(null);
        stopScan();
        if (gatt != null) { try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) {} gatt = null; }
        state = St.IDLE;
        append((ok ? "✓ " : "✕ ") + detail);
    }

    // ======================= Trames (crypto via Crypto) =======================
    private String tid() { return UUID.randomUUID().toString().replace("-", ""); }
    private String date() { return new SimpleDateFormat("yyMMddHHmmssSSS", Locale.US).format(new Date()); }

    private byte[] buildA001() throws Exception {
        String tid = tid(), date = date();
        String body = "{\"userType\":\"" + BTKEY_ID + "\",\"btkeyId\":\"" + BTKEY_ID + "\"}";
        String checkSrc = body + " " + new String(Crypto.AES_LOGIN_KEY, "UTF-8") + " " + tid;
        byte[] sig = Crypto.rsaSign(Crypto.md5HexLower(checkSrc).getBytes("UTF-8"));
        String origin = "AT A001 1.0 " + tid + " " + date + " " + body + " " + Crypto.toHex(sig, true);
        byte[] ct = Crypto.aesEncrypt(origin.getBytes("UTF-8"), Crypto.AES_LOGIN_KEY);
        return Crypto.concat(Crypto.le4(ct.length), ct);
    }

    private byte[] sessionFromA001(byte[] raw) throws Exception {
        String txt = decrypt(raw, Crypto.AES_LOGIN_KEY);
        if (txt == null || !"0".equals(json(txt, "resCode"))) return null;
        String rk = json(txt, "rk");
        if (rk == null) return null;
        return Crypto.rsaDecrypt(Crypto.fromHex(rk));
    }

    /** Construit la trame applicative (B001 ou brute) avec la session key. */
    private byte[] buildAppFrame() throws Exception {
        String cls = frameParts[0], body = frameParts[1];
        int check = Integer.parseInt(frameParts[2]);
        String tid = tid(), date = date();
        String header = "AT " + cls + " 1.0 " + tid + " " + date;
        String origin;
        if (check == 2) origin = header + " " + body;
        else {
            String checkSrc = body + " " + new String(sessionKey, "UTF-8") + " " + tid;
            String c = (check == 1) ? Crypto.md5HexLower(checkSrc) : Crypto.md5HexUpper(checkSrc);
            origin = header + " " + body + " " + c;
        }
        byte[] ct = Crypto.aesEncrypt(origin.getBytes("UTF-8"), sessionKey);
        return Crypto.concat(Crypto.le4(ct.length), ct);
    }

    private String decrypt(byte[] raw, byte[] key) {
        try {
            if (raw.length < 4) return null;
            int need = Crypto.le4ToInt(raw, 0);
            if (need <= 0 || 4 + need > raw.length) need = raw.length - 4;
            byte[] ct = Arrays.copyOfRange(raw, 4, 4 + need);
            return new String(Crypto.aesDecrypt(ct, key), "UTF-8");
        } catch (Exception e) { return null; }
    }

    private static String json(String t, String k) {
        int i = t.indexOf("\"" + k + "\""); if (i < 0) return null;
        int c = t.indexOf(':', i + k.length() + 2); if (c < 0) return null;
        int q1 = t.indexOf('"', c + 1); if (q1 < 0) return null;
        int q2 = t.indexOf('"', q1 + 1); if (q2 < 0) return null;
        return t.substring(q1 + 1, q2);
    }

    // ======================= Permissions =======================
    private String[] perms() {
        if (Build.VERSION.SDK_INT >= 31)
            return new String[]{ Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT };
        return new String[]{ Manifest.permission.ACCESS_FINE_LOCATION };
    }
    private boolean hasPerms() {
        for (String p : perms()) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }
    private void requestPerms() { if (!hasPerms()) requestPermissions(perms(), 1); }

    // ======================= Helpers UI =======================
    private void status(final String s) { append("   · " + s); }
    private void append(final String s) {
        runOnUiThread(new Runnable() { public void run() {
            log.append(s + "\n");
            logScroll.post(new Runnable() { public void run() { logScroll.fullScroll(View.FOCUS_DOWN); } });
        }});
    }
    private String ts() { return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()); }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private TextView title(String t) { TextView v = new TextView(this); v.setText(t); v.setTextColor(HI);
        v.setTextSize(22); v.setTypeface(Typeface.DEFAULT_BOLD); return v; }
    private TextView subtitle(String t) { TextView v = new TextView(this); v.setText(t); v.setTextColor(MID);
        v.setTextSize(12); v.setPadding(0,dp(2),0,dp(8)); return v; }
    private TextView header(String t) { TextView v = new TextView(this); v.setText(t.toUpperCase()); v.setTextColor(MID);
        v.setTextSize(11); v.setTypeface(Typeface.DEFAULT_BOLD); v.setPadding(dp(2),dp(16),0,dp(6)); return v; }
    private LinearLayout card() { LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable(); bg.setColor(CARD); bg.setCornerRadius(dp(14));
        c.setBackground(bg); int q = dp(10); c.setPadding(q,q,q,q); return c; }
    private LinearLayout roww() { LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0,dp(6),0,0); return r; }
    private LinearLayout.LayoutParams flex() { LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); lp.setMargins(dp(3),dp(3),dp(3),dp(3)); return lp; }
    private EditText input(String hint, int type) {
        EditText e = new EditText(this); e.setHint(hint); e.setInputType(type);
        e.setTextColor(HI); e.setHintTextColor(MID); e.setTextSize(13);
        GradientDrawable bg = new GradientDrawable(); bg.setColor(Color.parseColor("#0F1520"));
        bg.setCornerRadius(dp(10)); bg.setStroke(dp(1), Color.parseColor("#2A3444"));
        e.setBackground(bg); int q = dp(10); e.setPadding(q,q,q,q);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0,dp(4),0,dp(4)); e.setLayoutParams(lp); return e;
    }
    private Button btn(String text, int color, final Runnable a) {
        Button b = new Button(this); b.setText(text); b.setAllCaps(false); b.setTextColor(Color.WHITE);
        b.setTextSize(14); b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable bg = new GradientDrawable(); bg.setColor(color); bg.setCornerRadius(dp(12)); b.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        lp.setMargins(0,dp(6),0,0); b.setLayoutParams(lp);
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.run(); } }); return b;
    }
    private Button small(String text, int color, final Runnable a) {
        Button b = new Button(this); b.setText(text); b.setAllCaps(false); b.setTextColor(Color.WHITE);
        b.setTextSize(12); b.setTypeface(Typeface.DEFAULT_BOLD); b.setPadding(0,0,0,0);
        GradientDrawable bg = new GradientDrawable(); bg.setColor(color); bg.setCornerRadius(dp(10));
        b.setBackground(bg); b.setMinHeight(dp(44));
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { a.run(); } }); return b;
    }

    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) {
        if (!hasPerms()) toast("Autorisation Bluetooth nécessaire.");
    }
}

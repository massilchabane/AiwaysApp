package net.openaiways.aiwaysapp;

import android.annotation.SuppressLint;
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
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.UUID;

/**
 * BLE avec MÉMORISATION de la voiture + connexion maintenue.
 *  - 1re fois : scan AICHI_* → mémorise l'adresse MAC.
 *  - ensuite  : connexion DIRECTE par MAC (pas de re-scan). Repli sur scan si échec.
 *  - la connexion + la clé de session restent vivantes ~45 s → les commandes
 *    suivantes partent instantanément (pas de re-scan ni re-auth).
 *  - file de commandes : on peut enchaîner les appuis.
 */
@SuppressLint("MissingPermission")
public class BleManager {

    public interface Listener {
        void onStatus(String s);
        void onResult(String label, boolean ok, String detail);
        void onConnection(boolean connected);
    }

    private static final UUID WRITE_UUID  = UUID.fromString("00002b70-0000-1000-8000-00805f9b34fb");
    private static final UUID NOTIFY_UUID = UUID.fromString("00002b71-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD        = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final int CHUNK = 20;

    private static final long CONNECT_TIMEOUT = 13000;
    private static final long CMD_TIMEOUT     = 11000;
    private static final long IDLE_TIMEOUT    = 45000;

    private enum St { DISCONNECTED, SCANNING, CONNECTING, DISCOVER, AUTH, READY, SENDING }

    private static final class Cmd {
        final String label, type, param;
        Cmd(String l, String t, String p) { label = l; type = t; param = p; }
    }

    private final Context ctx;
    private final Listener cb;
    private final Store store;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final BluetoothAdapter adapter;

    private BluetoothLeScanner scanner;
    private ScanCallback scanCb;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeChar, notifyChar;

    private St state = St.DISCONNECTED;
    private byte[] sessionKey;
    private final ByteArrayOutputStream rx = new ByteArrayOutputStream();
    private final Deque<byte[]> wq = new ArrayDeque<>();
    private final Deque<Cmd> queue = new ArrayDeque<>();
    private Cmd inflight;
    private boolean triedScanFallback, triedReconnect;

    private final Runnable connectTO = new Runnable() { public void run() { onConnectTimeout(); } };
    private final Runnable cmdTO     = new Runnable() { public void run() { onCmdTimeout(); } };
    private final Runnable idleTO    = new Runnable() { public void run() { teardown("repos"); } };

    public BleManager(Context ctx, Listener cb) {
        this.ctx = ctx.getApplicationContext();
        this.cb = cb;
        this.store = new Store(this.ctx);
        BluetoothManager bm = (BluetoothManager) this.ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        this.adapter = bm != null ? bm.getAdapter() : null;
    }

    public boolean bluetoothReady() { return adapter != null && adapter.isEnabled(); }
    public boolean isConnected() { return state == St.READY || state == St.SENDING; }

    // ================= API publique =================
    public void send(String label, String type, String param) {
        if (!bluetoothReady()) { result(label, false, "Bluetooth éteint"); return; }
        queue.add(new Cmd(label, type, param));
        ui.post(this::pump);
    }

    /** Pré-connexion optionnelle (ouvre la session dès l'arrivée près de la voiture). */
    public void warmUp() {
        if (!bluetoothReady()) return;
        if (state == St.DISCONNECTED) connect();
    }

    public void shutdown() { teardown(null); }

    // ================= Pompe de la file =================
    private void pump() {
        if (inflight != null) return;              // une commande à la fois
        if (queue.isEmpty()) { armIdle(); return; }
        cancelIdle();
        inflight = queue.poll();
        triedReconnect = false;
        if (state == St.READY && gatt != null && sessionKey != null) {
            sendInflight();
        } else if (state == St.DISCONNECTED) {
            connect();
        } // sinon : connexion/auth en cours → sendInflight() sera appelé à READY
    }

    // ================= Connexion =================
    private void connect() {
        triedScanFallback = false;
        String mac = store.carMac();
        if (mac != null) {
            try {
                BluetoothDevice dev = adapter.getRemoteDevice(mac);
                status("Connexion à " + nameOr(mac) + " …");
                state = St.CONNECTING;
                rx.reset();
                gatt = dev.connectGatt(ctx, false, gattCb);
                ui.postDelayed(connectTO, CONNECT_TIMEOUT);
                return;
            } catch (Exception e) { /* MAC invalide → scan */ }
        }
        startScan();
    }

    private void onConnectTimeout() {
        if (state == St.CONNECTING && !triedScanFallback) {
            // la connexion directe par MAC a échoué → on scanne
            triedScanFallback = true;
            closeGatt();
            startScan();
        } else {
            failInflight("Voiture injoignable (timeout)");
            teardown(null);
        }
    }

    private void startScan() {
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { failInflight("Scanner BLE indisponible"); teardown(null); return; }
        status("Recherche de la voiture …");
        state = St.SCANNING;
        rx.reset();
        ui.removeCallbacks(connectTO);
        ui.postDelayed(connectTO, CONNECT_TIMEOUT);
        scanCb = new ScanCallback() {
            @Override public void onScanResult(int t, ScanResult r) {
                BluetoothDevice d = r.getDevice();
                String n = nameOf(d, r);
                if (n != null && n.startsWith("AICHI")) {
                    store.saveCar(d.getAddress(), n);   // mémorise pour la prochaine fois
                    stopScan();
                    status("Trouvée : " + n + " — connexion …");
                    state = St.CONNECTING;
                    gatt = d.connectGatt(ctx, false, gattCb);
                }
            }
            @Override public void onScanFailed(int e) { failInflight("Scan impossible (" + e + ")"); teardown(null); }
        };
        scanner.startScan(scanCb);
    }

    private final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int st, int ns) {
            if (ns == BluetoothGatt.STATE_CONNECTED) {
                ui.removeCallbacks(connectTO);
                state = St.DISCOVER;
                status("Connectée — services …");
                g.discoverServices();
            } else if (ns == BluetoothGatt.STATE_DISCONNECTED) {
                onDisconnected();
            }
        }
        @Override public void onServicesDiscovered(BluetoothGatt g, int st) {
            writeChar = null; notifyChar = null;
            for (BluetoothGattService s : g.getServices())
                for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                    if (c.getUuid().equals(WRITE_UUID)) writeChar = c;
                    if (c.getUuid().equals(NOTIFY_UUID)) notifyChar = c;
                }
            if (writeChar == null || notifyChar == null) { failInflight("Service BLE introuvable"); teardown(null); return; }
            g.setCharacteristicNotification(notifyChar, true);
            BluetoothGattDescriptor d = notifyChar.getDescriptor(CCCD);
            if (d != null) { d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); g.writeDescriptor(d); }
            else startAuth();
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int st) { startAuth(); }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int st) { drain(); }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            if (!c.getUuid().equals(NOTIFY_UUID)) return;
            byte[] v = c.getValue(); if (v != null) rx.write(v, 0, v.length);
            byte[] buf = rx.toByteArray();
            if (buf.length >= 4) {
                int need = Crypto.le4ToInt(buf, 0);
                if (need > 0 && need <= 65536 && buf.length - 4 >= need) onFrame(buf);
            }
        }
    };

    private void startAuth() {
        try {
            state = St.AUTH; rx.reset();
            status("Authentification …");
            enqueueFrame(Protocol.buildA001());
        } catch (Exception e) { failInflight("Auth échouée"); teardown(null); }
    }

    private void onFrame(byte[] frame) {
        try {
            if (state == St.AUTH) {
                byte[] sk = Protocol.sessionKeyFromResponse(frame);
                if (sk == null) { failInflight("Auth refusée (clé)"); teardown(null); return; }
                sessionKey = sk;
                state = St.READY;
                cb.onConnection(true);
                rx.reset();
                if (inflight != null) sendInflight(); else pump();
            } else if (state == St.SENDING) {
                ui.removeCallbacks(cmdTO);
                String rc = Protocol.responseResCode(frame, sessionKey);
                Cmd c = inflight; inflight = null;
                if (c != null) result(c.label, "0".equals(rc), "0".equals(rc) ? "OK" : "code " + rc);
                state = St.READY;
                rx.reset();
                pump();
            }
        } catch (Exception e) {
            failInflight("Erreur: " + e.getMessage());
            teardown(null);
        }
    }

    private void sendInflight() {
        try {
            state = St.SENDING; rx.reset();
            status("» " + inflight.label + " …");
            enqueueFrame(Protocol.buildCommand(sessionKey, inflight.type, inflight.param));
            ui.postDelayed(cmdTO, CMD_TIMEOUT);
        } catch (Exception e) { failInflight("Trame invalide"); teardown(null); }
    }

    private void onCmdTimeout() {
        // pas de réponse : session peut-être expirée → on retente une fois en reconnectant
        if (!triedReconnect && inflight != null) {
            triedReconnect = true;
            closeGatt();
            sessionKey = null;
            state = St.DISCONNECTED;
            cb.onConnection(false);
            connect();
        } else {
            failInflight("Pas de réponse");
            teardown(null);
        }
    }

    private void onDisconnected() {
        cb.onConnection(false);
        closeGatt();
        if (inflight != null && !triedReconnect) {
            triedReconnect = true;
            sessionKey = null;
            state = St.DISCONNECTED;
            connect();                 // reconnexion transparente
        } else if (inflight != null) {
            failInflight("Connexion perdue");
            state = St.DISCONNECTED;
        } else {
            state = St.DISCONNECTED;
            sessionKey = null;
        }
    }

    // ================= Écriture (chunks 20o) =================
    private void enqueueFrame(byte[] f) {
        for (int i = 0; i < f.length; i += CHUNK)
            wq.add(Arrays.copyOfRange(f, i, Math.min(i + CHUNK, f.length)));
        drain();
    }
    private void drain() {
        byte[] c = wq.poll();
        if (c == null || gatt == null || writeChar == null) return;
        writeChar.setValue(c);
        writeChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        gatt.writeCharacteristic(writeChar);
    }

    // ================= Cycle de vie =================
    private void armIdle()   { cancelIdle(); if (isConnected()) ui.postDelayed(idleTO, IDLE_TIMEOUT); }
    private void cancelIdle(){ ui.removeCallbacks(idleTO); }

    private void teardown(String reason) {
        ui.removeCallbacks(connectTO); ui.removeCallbacks(cmdTO); cancelIdle();
        stopScan();
        closeGatt();
        wq.clear();
        sessionKey = null;
        boolean wasConn = isConnected();
        state = St.DISCONNECTED;
        if (wasConn || reason != null) cb.onConnection(false);
    }
    private void closeGatt() {
        if (gatt != null) { try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) {} gatt = null; }
        writeChar = null; notifyChar = null; wq.clear();
    }
    private void stopScan() {
        try { if (scanner != null && scanCb != null) scanner.stopScan(scanCb); } catch (Exception ignored) {}
        scanCb = null;
    }

    private void failInflight(String msg) {
        Cmd c = inflight; inflight = null;
        if (c != null) result(c.label, false, msg);
    }

    // ================= Helpers =================
    private String nameOf(BluetoothDevice d, ScanResult r) {
        try {
            if (r.getScanRecord() != null && r.getScanRecord().getDeviceName() != null)
                return r.getScanRecord().getDeviceName();
            return d.getName();
        } catch (Exception e) { return null; }
    }
    private String nameOr(String mac) { String n = store.carName(); return n != null ? n : mac; }

    private void status(final String s) { ui.post(() -> cb.onStatus(s)); }
    private void result(final String l, final boolean ok, final String d) { ui.post(() -> cb.onResult(l, ok, d)); }
}

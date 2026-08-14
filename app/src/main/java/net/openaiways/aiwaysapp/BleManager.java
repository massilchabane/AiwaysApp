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
import java.util.Deque;
import java.util.UUID;

/**
 * Fuehrt EINEN Steuerbefehl aus: Scan(AICHI_*) -> Connect -> Notify -> A001-Auth ->
 * Session-Key -> B001-Befehl -> resCode -> Disconnect. Pro Befehl eine frische Verbindung
 * (robust, wie der verifizierte Python-Client).
 */
@SuppressLint("MissingPermission")
public class BleManager {

    public interface Listener {
        void status(String s);
        void done(boolean ok, String detail);
    }

    private static final UUID WRITE_UUID  = UUID.fromString("00002b70-0000-1000-8000-00805f9b34fb");
    private static final UUID NOTIFY_UUID = UUID.fromString("00002b71-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD        = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final int CHUNK = 20;

    private enum State { IDLE, SCANNING, CONNECTING, AUTH_WAIT, CMD_WAIT }

    private final Context ctx;
    private final Listener cb;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final BluetoothAdapter adapter;

    private BluetoothLeScanner scanner;
    private ScanCallback scanCb;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeChar, notifyChar;

    private State state = State.IDLE;
    private String pendingType, pendingLabel, pendingParam;
    private byte[] sessionKey;
    private final ByteArrayOutputStream rx = new ByteArrayOutputStream();
    private final Deque<byte[]> writeQueue = new ArrayDeque<>();
    private boolean finished;

    public BleManager(Context ctx, Listener cb) {
        this.ctx = ctx.getApplicationContext();
        this.cb = cb;
        BluetoothManager bm = (BluetoothManager) this.ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        this.adapter = bm != null ? bm.getAdapter() : null;
    }

    private void status(final String s) { ui.post(new Runnable() { public void run() { cb.status(s); } }); }

    private void finish(final boolean ok, final String detail) {
        if (finished) return;
        finished = true;
        ui.removeCallbacksAndMessages(null);
        stopScan();
        if (gatt != null) {
            try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) {}
            gatt = null;
        }
        state = State.IDLE;
        ui.post(new Runnable() { public void run() { cb.done(ok, detail); } });
    }

    public void executeCommand(String label, String typeStr) {
        executeCommand(label, typeStr, null);
    }

    public void executeCommand(String label, String typeStr, String paramJson) {
        if (adapter == null || !adapter.isEnabled()) {
            cb.done(false, "Bluetooth ist aus.");
            return;
        }
        this.pendingLabel = label;
        this.pendingType = typeStr;
        this.pendingParam = paramJson;
        this.sessionKey = null;
        this.finished = false;
        rx.reset();
        writeQueue.clear();
        state = State.SCANNING;
        startScan();
        // Gesamt-Timeout
        ui.postDelayed(new Runnable() { public void run() { finish(false, "Timeout — kein Auto gefunden/verbunden."); } }, 25000);
    }

    // --- Scan ---
    private void startScan() {
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { finish(false, "BLE-Scanner nicht verfuegbar."); return; }
        status("Suche Fahrzeug (AICHI_*) ...");
        scanCb = new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult result) {
                BluetoothDevice dev = result.getDevice();
                String name = dev != null ? safeName(dev, result) : null;
                if (name != null && name.startsWith("AICHI")) {
                    status("Gefunden: " + name + " — verbinde ...");
                    stopScan();
                    connect(dev);
                }
            }
            @Override public void onScanFailed(int errorCode) { finish(false, "Scan-Fehler " + errorCode); }
        };
        scanner.startScan(scanCb);
    }

    private String safeName(BluetoothDevice dev, ScanResult r) {
        try {
            if (r.getScanRecord() != null && r.getScanRecord().getDeviceName() != null)
                return r.getScanRecord().getDeviceName();
            return dev.getName();
        } catch (Exception e) { return null; }
    }

    private void stopScan() {
        try { if (scanner != null && scanCb != null) scanner.stopScan(scanCb); } catch (Exception ignored) {}
        scanCb = null;
    }

    // --- Connect / GATT ---
    private void connect(BluetoothDevice dev) {
        state = State.CONNECTING;
        gatt = dev.connectGatt(ctx, false, gattCb);
    }

    private final BluetoothGattCallback gattCb = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int st, int newState) {
            if (newState == BluetoothGatt.STATE_CONNECTED) {
                status("Verbunden — Dienste ...");
                g.discoverServices();
            } else if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                if (!finished) finish(false, "Verbindung getrennt.");
            }
        }

        @Override public void onServicesDiscovered(BluetoothGatt g, int st) {
            for (BluetoothGattService svc : g.getServices()) {
                for (BluetoothGattCharacteristic ch : svc.getCharacteristics()) {
                    if (ch.getUuid().equals(WRITE_UUID)) writeChar = ch;
                    if (ch.getUuid().equals(NOTIFY_UUID)) notifyChar = ch;
                }
            }
            if (writeChar == null || notifyChar == null) { finish(false, "Characteristics nicht gefunden."); return; }
            g.setCharacteristicNotification(notifyChar, true);
            BluetoothGattDescriptor d = notifyChar.getDescriptor(CCCD);
            if (d != null) {
                d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                g.writeDescriptor(d);
            } else {
                startAuth();
            }
        }

        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int st) {
            startAuth();
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic ch, int st) {
            drainQueue();
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
            if (!ch.getUuid().equals(NOTIFY_UUID)) return;
            byte[] v = ch.getValue();
            if (v != null) rx.write(v, 0, v.length);
            byte[] buf = rx.toByteArray();
            if (Protocol.isComplete(buf, buf.length)) onFrame(buf);
        }
    };

    private void startAuth() {
        try {
            state = State.AUTH_WAIT;
            rx.reset();
            status("Authentifiziere ...");
            enqueueFrame(Protocol.buildA001());
        } catch (Exception e) { finish(false, "Auth-Frame Fehler: " + e.getMessage()); }
    }

    private void onFrame(byte[] frame) {
        try {
            if (state == State.AUTH_WAIT) {
                byte[] sk = Protocol.sessionKeyFromResponse(frame);
                if (sk == null) { finish(false, "Auth abgelehnt (Key/ac_public_key.pem pruefen)."); return; }
                sessionKey = sk;
                state = State.CMD_WAIT;
                rx.reset();
                status(pendingLabel + " ...");
                enqueueFrame(Protocol.buildCommand(sessionKey, pendingType, pendingParam));
            } else if (state == State.CMD_WAIT) {
                String rc = Protocol.responseResCode(frame, sessionKey);
                if ("0".equals(rc)) finish(true, pendingLabel + ": OK");
                else finish(false, pendingLabel + ": resCode=" + rc);
            }
        } catch (Exception e) { finish(false, "Fehler: " + e.getMessage()); }
    }

    // --- Write-Queue (20-B-Chunks, write-with-response, sequentiell) ---
    private void enqueueFrame(byte[] frame) {
        for (int i = 0; i < frame.length; i += CHUNK) {
            int end = Math.min(i + CHUNK, frame.length);
            byte[] chunk = new byte[end - i];
            System.arraycopy(frame, i, chunk, 0, end - i);
            writeQueue.add(chunk);
        }
        drainQueue();
    }

    private void drainQueue() {
        byte[] chunk = writeQueue.poll();
        if (chunk == null || gatt == null || writeChar == null) return;
        writeChar.setValue(chunk);
        writeChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        gatt.writeCharacteristic(writeChar);
    }
}

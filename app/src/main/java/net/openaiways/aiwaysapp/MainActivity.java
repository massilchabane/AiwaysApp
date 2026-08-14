package net.openaiways.aiwaysapp;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * AiwaysApp — BLE-Fernsteuerung fuer den eigenen Aiways U5 (Community-Key).
 * Ein Tap = frische Verbindung: Scan -> A001-Auth -> B001-Befehl -> resCode.
 */
public class MainActivity extends Activity implements BleManager.Listener {

    private TextView statusView;
    private final List<Button> buttons = new ArrayList<>();
    private BleManager ble;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        ble = new BleManager(this, this);
        buildUi();
        requestBlePermissions();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        root.setPadding(p, p, p, p);
        root.setBackgroundColor(Color.parseColor("#0E1116"));

        TextView title = new TextView(this);
        title.setText("AiwaysApp");
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.WHITE);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("BLE-Fernsteuerung fuer den eigenen U5");
        sub.setTextColor(Color.parseColor("#9AA4B2"));
        sub.setPadding(0, dp(2), 0, dp(14));
        root.addView(sub);

        // Buttons in 2-Spalten-Reihen
        LinearLayout row = null;
        int col = 0;
        for (Map.Entry<String, String> e : Protocol.COMMANDS.entrySet()) {
            if (col == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(0, 0, 0, dp(10));
                root.addView(row);
            }
            row.addView(makeButton(e.getKey(), e.getValue()), colParams());
            col = (col + 1) % 2;
        }
        if (col == 1) row.addView(spacer(), colParams());  // Reihe auffuellen

        statusView = new TextView(this);
        statusView.setText("Bereit. Bluetooth an, in der Naehe des Autos, dann tippen.");
        statusView.setTextColor(Color.parseColor("#C7D0DB"));
        statusView.setPadding(0, dp(12), 0, 0);
        statusView.setTextSize(14);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(statusView);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(scroll, sp);

        setContentView(root);
    }

    private LinearLayout.LayoutParams colParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, dp(64), 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        return lp;
    }

    private View spacer() {
        View v = new View(this);
        return v;
    }

    private Button makeButton(final String label, final String typeStr) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.parseColor("#1E6FEB"));
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onCommand(label, typeStr); }
        });
        buttons.add(b);
        return b;
    }

    private void onCommand(String label, String typeStr) {
        if (busy) return;
        if (!hasBlePermissions()) { requestBlePermissions(); return; }
        busy = true;
        setButtonsEnabled(false);
        statusView.setText("» " + label + " …\n");
        ble.executeCommand(label, typeStr);
    }

    private void setButtonsEnabled(boolean en) {
        for (Button b : buttons) {
            b.setEnabled(en);
            b.setAlpha(en ? 1f : 0.5f);
        }
    }

    // --- BleManager.Listener ---
    @Override public void status(String sMsg) {
        statusView.setText(statusView.getText() + "\n" + sMsg);
    }

    @Override public void done(boolean ok, String detail) {
        busy = false;
        setButtonsEnabled(true);
        statusView.setText(statusView.getText() + "\n" + (ok ? "✓ " : "✗ ") + detail);
        Toast.makeText(this, (ok ? "✓ " : "✗ ") + detail, Toast.LENGTH_SHORT).show();
    }

    // --- Permissions ---
    private String[] neededPerms() {
        if (Build.VERSION.SDK_INT >= 31) {
            return new String[]{ Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT };
        }
        return new String[]{ Manifest.permission.ACCESS_FINE_LOCATION };
    }

    private boolean hasBlePermissions() {
        for (String perm : neededPerms()) {
            if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    private void requestBlePermissions() {
        if (!hasBlePermissions()) requestPermissions(neededPerms(), 1);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] grant) {
        if (!hasBlePermissions()) {
            Toast.makeText(this, "Bluetooth-Berechtigung noetig zum Scannen/Verbinden.",
                    Toast.LENGTH_LONG).show();
        }
    }
}

package net.openaiways.aiwaysapp;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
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

    // Farbpalette (dunkles, modernes Theme)
    private static final int BG_TOP     = Color.parseColor("#0B0E14");
    private static final int BG_BOTTOM  = Color.parseColor("#131A26");
    private static final int CARD       = Color.parseColor("#1A2130");
    private static final int TEXT_HI    = Color.parseColor("#F2F5FA");
    private static final int TEXT_MID   = Color.parseColor("#9AA6B8");
    private static final int ACCENT     = Color.parseColor("#3B82F6"); // blau
    private static final int TEAL       = Color.parseColor("#14B8A6");
    private static final int AMBER      = Color.parseColor("#F59E0B");
    private static final int GREEN      = Color.parseColor("#22C55E");
    private static final int SLATE      = Color.parseColor("#64748B");
    private static final int DANGER     = Color.parseColor("#EF4444");

    private TextView statusView;
    private TextView tempView;
    private TextView dot;
    private final List<Button> buttons = new ArrayList<>();
    private BleManager ble;
    private boolean busy = false;

    private int tempTimesTen = 215;          // 21.5 C
    private static final int TEMP_MIN = 160; // 16.0 C
    private static final int TEMP_MAX = 300; // 30.0 C
    private static final int TEMP_STEP = 5;  // 0.5 C

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        ble = new BleManager(this, this);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(BG_TOP);
            getWindow().setNavigationBarColor(BG_BOTTOM);
        }
        setContentView(buildUi());
        requestBlePermissions();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    // ---------------- UI-Aufbau ----------------
    private View buildUi() {
        ScrollView scroller = new ScrollView(this);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{ BG_TOP, BG_BOTTOM });
        scroller.setBackground(bg);
        scroller.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(18);
        root.setPadding(p, dp(22), p, dp(22));
        scroller.addView(root);

        root.addView(buildHeader());

        root.addView(sectionHeader("Türen & Kofferraum"));
        root.addView(card(new String[]{ "Entriegeln", "Verriegeln", "Kofferraum" },
                new int[]{ ACCENT, ACCENT, ACCENT }));

        root.addView(sectionHeader("Fenster & Dach"));
        root.addView(card(new String[]{ "Fenster hoch", "Fenster runter",
                        "Schiebedach kippen", "Schiebedach zu" },
                new int[]{ TEAL, TEAL, TEAL, TEAL }));

        root.addView(sectionHeader("Signale"));
        root.addView(card(new String[]{ "Blinker", "Hupe" },
                new int[]{ AMBER, AMBER }));

        root.addView(sectionHeader("Klima"));
        root.addView(buildClimateCard());

        // Statuszeile
        TextView lbl = sectionHeader("Status");
        root.addView(lbl);
        statusView = new TextView(this);
        statusView.setText("Bereit. Bluetooth an, in der Nähe des Autos, dann tippen.");
        statusView.setTextColor(TEXT_MID);
        statusView.setTextSize(13);
        statusView.setLineSpacing(dp(2), 1f);
        LinearLayout statusCard = cardContainer();
        statusCard.addView(statusView);
        root.addView(statusCard);

        return scroller;
    }

    private View buildHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, dp(8));

        // Icon-Badge
        TextView badge = new TextView(this);
        badge.setText("ᛒ");                    // Bluetooth-artige Rune als Marke
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(22);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        int sz = dp(46);
        GradientDrawable badgeBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{ ACCENT, Color.parseColor("#2563EB") });
        badgeBg.setCornerRadius(dp(14));
        badge.setBackground(badgeBg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(sz, sz);
        blp.rightMargin = dp(14);
        row.addView(badge, blp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("AiwaysApp");
        title.setTextColor(TEXT_HI);
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(title);
        TextView sub = new TextView(this);
        sub.setText("Fernsteuerung für deinen U5");
        sub.setTextColor(TEXT_MID);
        sub.setTextSize(13);
        col.addView(sub);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(col, clp);

        // Status-Punkt
        dot = new TextView(this);
        dot.setText("●");
        dot.setTextColor(SLATE);
        dot.setTextSize(16);
        row.addView(dot);

        return row;
    }

    private TextView sectionHeader(String text) {
        TextView t = new TextView(this);
        t.setText(text.toUpperCase());
        t.setTextColor(TEXT_MID);
        t.setTextSize(11);
        t.setLetterSpacing(0.12f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(4), dp(16), 0, dp(8));
        return t;
    }

    private LinearLayout cardContainer() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), Color.parseColor("#242C3B"));
        c.setBackground(bg);
        int q = dp(12);
        c.setPadding(q, q, q, q);
        return c;
    }

    /** Karte mit 2-Spalten-Button-Grid. */
    private View card(String[] labels, int[] colors) {
        LinearLayout c = cardContainer();
        LinearLayout row = null;
        for (int i = 0; i < labels.length; i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                c.addView(row);
            }
            row.addView(makeCmdButton(labels[i], colors[i]), colParams(i % 2 == 0));
        }
        if (labels.length % 2 == 1) row.addView(new View(this), colParams(false));
        return c;
    }

    private LinearLayout.LayoutParams colParams(boolean left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(58), 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        return lp;
    }

    private Button makeCmdButton(final String label, int color) {
        final String type = Protocol.COMMANDS.get(label);
        Button b = styledButton(label, color);
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onCommand(label, type, null); }
        });
        return b;
    }

    private Button styledButton(String label, int color) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(pressable(color, dp(14)));
        buttons.add(b);
        return b;
    }

    /** gefuellter Button mit gedrueckt-Zustand. */
    private StateListDrawable pressable(int base, int radius) {
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(base);
        normal.setCornerRadius(radius);
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(darken(base, 0.78f));
        pressed.setCornerRadius(radius);
        GradientDrawable disabled = new GradientDrawable();
        disabled.setColor(darken(base, 0.45f));
        disabled.setCornerRadius(radius);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{ -android.R.attr.state_enabled }, disabled);
        sl.addState(new int[]{ android.R.attr.state_pressed }, pressed);
        sl.addState(new int[]{}, normal);
        return sl;
    }

    private int darken(int c, float f) {
        int r = (int) (Color.red(c) * f);
        int g = (int) (Color.green(c) * f);
        int b = (int) (Color.blue(c) * f);
        return Color.rgb(r, g, b);
    }

    // ---------------- Klima ----------------
    private View buildClimateCard() {
        LinearLayout c = cardContainer();

        // Temperatur-Stepper
        LinearLayout tempRow = new LinearLayout(this);
        tempRow.setOrientation(LinearLayout.HORIZONTAL);
        tempRow.setGravity(Gravity.CENTER_VERTICAL);
        tempRow.setPadding(dp(4), dp(4), dp(4), dp(10));

        Button minus = roundIconButton("−");
        minus.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { changeTemp(-TEMP_STEP); }
        });
        Button plus = roundIconButton("+");
        plus.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { changeTemp(+TEMP_STEP); }
        });

        tempView = new TextView(this);
        tempView.setGravity(Gravity.CENTER);
        tempView.setTextColor(TEXT_HI);
        tempView.setTextSize(26);
        tempView.setTypeface(Typeface.DEFAULT_BOLD);
        updateTempView();

        tempRow.addView(minus, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout.LayoutParams tvp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tempRow.addView(tempView, tvp);
        tempRow.addView(plus, new LinearLayout.LayoutParams(dp(52), dp(52)));
        c.addView(tempRow);

        // An / Aus
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        Button on = styledButton("Klima AN", GREEN);
        on.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                onCommand("Klima AN (" + tempLabel() + ")",
                        Protocol.CLIMATE_ON, Protocol.climateParam(tempTimesTen));
            }
        });
        Button off = styledButton("Klima AUS", SLATE);
        off.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onCommand("Klima AUS", Protocol.CLIMATE_OFF, null); }
        });

        btnRow.addView(on, colParams(true));
        btnRow.addView(off, colParams(false));
        c.addView(btnRow);

        return c;
    }

    private Button roundIconButton(String glyph) {
        Button b = new Button(this);
        b.setText(glyph);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(22);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(0, 0, 0, 0);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor("#26303F"));
        normal.setCornerRadius(dp(26));
        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(ACCENT);
        pressed.setCornerRadius(dp(26));
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{ android.R.attr.state_pressed }, pressed);
        sl.addState(new int[]{}, normal);
        b.setBackground(sl);
        buttons.add(b);
        return b;
    }

    private void changeTemp(int delta) {
        tempTimesTen = Math.max(TEMP_MIN, Math.min(TEMP_MAX, tempTimesTen + delta));
        updateTempView();
    }

    private String tempLabel() {
        return (tempTimesTen / 10) + "." + (tempTimesTen % 10) + " °C";
    }

    private void updateTempView() {
        if (tempView != null) tempView.setText(tempLabel());
    }

    // ---------------- Befehl ausfuehren ----------------
    private void onCommand(String label, String typeStr, String paramJson) {
        if (busy) return;
        if (typeStr == null) { toast("Unbekannter Befehl."); return; }
        if (!hasBlePermissions()) { requestBlePermissions(); return; }
        busy = true;
        setButtonsEnabled(false);
        setDot(AMBER);
        statusView.setText("» " + label + " …");
        ble.executeCommand(label, typeStr, paramJson);
    }

    private void setButtonsEnabled(boolean en) {
        for (Button b : buttons) {
            b.setEnabled(en);
            b.setAlpha(en ? 1f : 0.55f);
        }
    }

    private void setDot(int color) { if (dot != null) dot.setTextColor(color); }

    // --- BleManager.Listener ---
    @Override public void status(String sMsg) {
        statusView.setText(statusView.getText() + "\n" + sMsg);
    }

    @Override public void done(boolean ok, String detail) {
        busy = false;
        setButtonsEnabled(true);
        setDot(ok ? GREEN : DANGER);
        statusView.setText(statusView.getText() + "\n" + (ok ? "✓ " : "✕ ") + detail);
        Toast.makeText(this, (ok ? "✓ " : "✕ ") + detail, Toast.LENGTH_SHORT).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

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
            Toast.makeText(this, "Bluetooth-Berechtigung nötig zum Scannen/Verbinden.",
                    Toast.LENGTH_LONG).show();
        }
    }
}

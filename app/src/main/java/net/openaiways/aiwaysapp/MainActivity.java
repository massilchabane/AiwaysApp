package net.openaiways.aiwaysapp;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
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

/**
 * AiwaysApp — Phase 1 (BLE pur) : tableau de bord pour l'Aiways U5.
 * La voiture est mémorisée au 1er scan ; ensuite connexion directe (plus de re-scan).
 */
public class MainActivity extends Activity implements BleManager.Listener {

    private static final int BG_TOP    = Color.parseColor("#0B0E14");
    private static final int BG_BOTTOM = Color.parseColor("#131A26");
    private static final int CARD      = Color.parseColor("#1A2130");
    private static final int STROKE    = Color.parseColor("#242C3B");
    private static final int TEXT_HI   = Color.parseColor("#F2F5FA");
    private static final int TEXT_MID  = Color.parseColor("#9AA6B8");
    private static final int ACCENT    = Color.parseColor("#1E6BFF");
    private static final int TEAL      = Color.parseColor("#14B8A6");
    private static final int AMBER     = Color.parseColor("#F59E0B");
    private static final int GREEN     = Color.parseColor("#22C55E");
    private static final int SLATE     = Color.parseColor("#64748B");
    private static final int DANGER    = Color.parseColor("#EF4444");

    private BleManager ble;
    private Store store;
    private CarView car;
    private TextView statusView, carName, dot, tempView, fanView;
    private final List<Button> buttons = new ArrayList<>();

    private int pending = 0;                 // nb de commandes en vol (grise les boutons)
    private int tempTimesTen = 215;
    private int fan = 3;
    private static final int TEMP_MIN = 160, TEMP_MAX = 300, TEMP_STEP = 5;
    private static final int FAN_MIN = 1, FAN_MAX = 7;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        store = new Store(this);
        ble = new BleManager(this, this);
        tempTimesTen = store.temp();
        fan = store.fan();
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(BG_TOP);
            getWindow().setNavigationBarColor(BG_BOTTOM);
        }
        setContentView(buildUi());
        refreshCarName();
        requestBlePermissions();
    }

    @Override protected void onDestroy() { super.onDestroy(); if (ble != null) ble.shutdown(); }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    // ---------------- UI ----------------
    private View buildUi() {
        ScrollView scroller = new ScrollView(this);
        scroller.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{ BG_TOP, BG_BOTTOM }));
        scroller.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(18);
        root.setPadding(p, dp(20), p, dp(24));
        scroller.addView(root);

        root.addView(buildHeader());

        // Carte voiture (profil U5)
        LinearLayout carCard = cardContainer();
        car = new CarView(this);
        carCard.addView(car, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView hint = new TextView(this);
        hint.setText("État détaillé (batterie, pneus, recharge) : bientôt — Phase 2");
        hint.setTextColor(SLATE);
        hint.setTextSize(11);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(6), 0, 0);
        carCard.addView(hint);
        root.addView(carCard);

        root.addView(sectionHeader("Portes & coffre"));
        root.addView(card(new String[]{ "Déverrouiller", "Verrouiller", "Coffre" },
                new String[]{ Protocol.UNLOCK, Protocol.LOCK, Protocol.TRUNK },
                new int[]{ ACCENT, ACCENT, SLATE }));

        root.addView(sectionHeader("Fenêtres & toit"));
        root.addView(card(new String[]{ "Fenêtres ↑", "Fenêtres ↓", "Toit entrouvrir", "Toit fermer" },
                new String[]{ Protocol.WINDOW_UP, Protocol.WINDOW_DOWN, Protocol.SUNROOF_TILT, Protocol.SUNROOF_CLOSE },
                new int[]{ TEAL, TEAL, TEAL, TEAL }));

        root.addView(sectionHeader("Signaux"));
        root.addView(card(new String[]{ "Appels de phares", "Klaxon" },
                new String[]{ Protocol.FLASH, Protocol.HORN },
                new int[]{ AMBER, AMBER }));

        root.addView(sectionHeader("Climatisation"));
        root.addView(buildClimateCard());

        root.addView(sectionHeader("État"));
        statusView = new TextView(this);
        statusView.setText("Prêt. Bluetooth activé, près de la voiture, puis appuie.");
        statusView.setTextColor(TEXT_MID);
        statusView.setTextSize(13);
        statusView.setLineSpacing(dp(2), 1f);
        LinearLayout statusCard = cardContainer();
        statusCard.addView(statusView);
        root.addView(statusCard);

        root.addView(buildFooter());
        return scroller;
    }

    private View buildHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, dp(8));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("Aiways U5");
        title.setTextColor(TEXT_HI);
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(title);
        carName = new TextView(this);
        carName.setTextColor(TEXT_MID);
        carName.setTextSize(13);
        col.addView(carName);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        dot = new TextView(this);
        dot.setText("●");
        dot.setTextColor(SLATE);
        dot.setTextSize(16);
        row.addView(dot);
        return row;
    }

    private View buildFooter() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(14), 0, 0);

        TextView forget = linkText("Oublier la voiture");
        forget.setOnClickListener(v -> {
            store.forgetCar();
            refreshCarName();
            toast("Voiture oubliée — nouveau scan au prochain appui.");
        });
        row.addView(forget, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView labo = linkText("Labo ⚙");
        labo.setGravity(Gravity.END);
        labo.setOnClickListener(v -> {
            try { startActivity(new Intent(this, LaboActivity.class)); }
            catch (Exception e) { toast("Labo indisponible"); }
        });
        row.addView(labo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private TextView linkText(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(TEXT_MID);
        t.setTextSize(13);
        t.setPadding(dp(4), dp(8), dp(4), dp(8));
        return t;
    }

    private void refreshCarName() {
        String n = store.carName();
        carName.setText(n != null ? "Mémorisée : " + n : "Aucune voiture mémorisée");
    }

    private TextView sectionHeader(String text) {
        TextView t = new TextView(this);
        t.setText(text.toUpperCase());
        t.setTextColor(TEXT_MID);
        t.setTextSize(11);
        t.setLetterSpacing(0.12f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(4), dp(18), 0, dp(8));
        return t;
    }

    private LinearLayout cardContainer() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), STROKE);
        c.setBackground(bg);
        int q = dp(12);
        c.setPadding(q, q, q, q);
        return c;
    }

    private View card(String[] labels, String[] types, int[] colors) {
        LinearLayout c = cardContainer();
        LinearLayout row = null;
        for (int i = 0; i < labels.length; i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                c.addView(row);
            }
            final String label = labels[i], type = types[i];
            Button b = styledButton(label, colors[i]);
            b.setOnClickListener(v -> onCommand(label, type, null));
            row.addView(b, colParams());
        }
        if (labels.length % 2 == 1) row.addView(new View(this), colParams());
        return c;
    }

    private LinearLayout.LayoutParams colParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(58), 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        return lp;
    }

    private Button styledButton(String label, int color) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(pressable(color, dp(14)));
        buttons.add(b);
        return b;
    }

    private StateListDrawable pressable(int base, int radius) {
        GradientDrawable normal = new GradientDrawable();   normal.setColor(base);                normal.setCornerRadius(radius);
        GradientDrawable pressed = new GradientDrawable();  pressed.setColor(darken(base, 0.78f)); pressed.setCornerRadius(radius);
        GradientDrawable disabled = new GradientDrawable(); disabled.setColor(darken(base, 0.45f));disabled.setCornerRadius(radius);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{ -android.R.attr.state_enabled }, disabled);
        sl.addState(new int[]{ android.R.attr.state_pressed }, pressed);
        sl.addState(new int[]{}, normal);
        return sl;
    }

    private int darken(int c, float f) {
        return Color.rgb((int)(Color.red(c)*f), (int)(Color.green(c)*f), (int)(Color.blue(c)*f));
    }

    // ---------------- Climatisation ----------------
    private View buildClimateCard() {
        LinearLayout c = cardContainer();

        c.addView(stepperRow("Température", true));
        c.addView(stepperRow("Ventilation", false));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, dp(6), 0, 0);
        Button on = styledButton("Démarrer clim", GREEN);
        on.setOnClickListener(v -> onCommand("Clim ON (" + tempLabel() + ", vent " + fan + ")",
                Protocol.CLIMATE_ON, Protocol.climateParam(tempTimesTen, fan)));
        Button off = styledButton("Arrêter clim", SLATE);
        off.setOnClickListener(v -> onCommand("Clim OFF", Protocol.CLIMATE_OFF, null));
        btnRow.addView(on, colParams());
        btnRow.addView(off, colParams());
        c.addView(btnRow);
        return c;
    }

    private View stepperRow(String label, final boolean isTemp) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(4), dp(4), dp(6));

        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextColor(TEXT_MID);
        lbl.setTextSize(14);
        row.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button minus = roundIconButton("−");
        TextView val = new TextView(this);
        val.setGravity(Gravity.CENTER);
        val.setTextColor(TEXT_HI);
        val.setTextSize(20);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setMinWidth(dp(86));
        Button plus = roundIconButton("+");
        if (isTemp) { tempView = val; updateTempView(); } else { fanView = val; updateFanView(); }

        minus.setOnClickListener(v -> { if (isTemp) changeTemp(-TEMP_STEP); else changeFan(-1); });
        plus.setOnClickListener(v -> { if (isTemp) changeTemp(+TEMP_STEP); else changeFan(+1); });

        row.addView(minus, new LinearLayout.LayoutParams(dp(46), dp(46)));
        row.addView(val);
        row.addView(plus, new LinearLayout.LayoutParams(dp(46), dp(46)));
        return row;
    }

    private Button roundIconButton(String glyph) {
        Button b = new Button(this);
        b.setText(glyph);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(20);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable normal = new GradientDrawable();  normal.setColor(Color.parseColor("#26303F")); normal.setCornerRadius(dp(23));
        GradientDrawable pressed = new GradientDrawable(); pressed.setColor(ACCENT);                     pressed.setCornerRadius(dp(23));
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{ android.R.attr.state_pressed }, pressed);
        sl.addState(new int[]{}, normal);
        b.setBackground(sl);
        buttons.add(b);
        return b;
    }

    private void changeTemp(int d) { tempTimesTen = Math.max(TEMP_MIN, Math.min(TEMP_MAX, tempTimesTen + d)); store.setTemp(tempTimesTen); updateTempView(); }
    private void changeFan(int d)  { fan = Math.max(FAN_MIN, Math.min(FAN_MAX, fan + d)); store.setFan(fan); updateFanView(); }
    private String tempLabel() { return (tempTimesTen / 10) + "." + (tempTimesTen % 10) + " °C"; }
    private void updateTempView() { if (tempView != null) tempView.setText(tempLabel()); }
    private void updateFanView()  { if (fanView != null) fanView.setText("niv. " + fan); }

    // ---------------- Commande ----------------
    private void onCommand(String label, String type, String param) {
        if (!hasBlePermissions()) { requestBlePermissions(); return; }
        if (!ble.bluetoothReady()) { toast("Active le Bluetooth."); return; }
        pending++;
        setButtonsEnabled(false);
        setDot(AMBER);
        appendStatus("» " + label + " …");
        ble.send(label, type, param);
    }

    private void setButtonsEnabled(boolean en) {
        for (Button b : buttons) { b.setEnabled(en); b.setAlpha(en ? 1f : 0.55f); }
    }
    private void setDot(int color) { if (dot != null) dot.setTextColor(color); }
    private void appendStatus(String s) { statusView.setText(s + "\n" + statusView.getText()); }

    // ---------------- BleManager.Listener ----------------
    @Override public void onStatus(String s) { appendStatus(s); }

    @Override public void onResult(String label, boolean ok, String detail) {
        if (pending > 0) pending--;
        if (pending == 0) setButtonsEnabled(true);
        setDot(ok ? GREEN : DANGER);
        appendStatus((ok ? "✓ " : "✕ ") + label + " — " + detail);
        if (ok) {
            if (Protocol.UNLOCK.equals(typeOf(label))) car.setLocked(false);
            if (Protocol.LOCK.equals(typeOf(label)))   car.setLocked(true);
        }
        refreshCarName();
    }

    @Override public void onConnection(boolean connected) {
        if (car != null) car.setConnected(connected);
        if (!connected && pending == 0) setDot(SLATE);
    }

    /** Devine le type depuis le libellé (pour l'affichage verrouillé/déverrouillé). */
    private String typeOf(String label) {
        if (label.startsWith("Déverrouiller")) return Protocol.UNLOCK;
        if (label.startsWith("Verrouiller"))   return Protocol.LOCK;
        return "";
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ---------------- Permissions ----------------
    private String[] neededPerms() {
        if (Build.VERSION.SDK_INT >= 31)
            return new String[]{ Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT };
        return new String[]{ Manifest.permission.ACCESS_FINE_LOCATION };
    }
    private boolean hasBlePermissions() {
        for (String perm : neededPerms())
            if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }
    private void requestBlePermissions() { if (!hasBlePermissions()) requestPermissions(neededPerms(), 1); }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] grant) {
        if (!hasBlePermissions())
            Toast.makeText(this, "Autorisation Bluetooth nécessaire pour scanner/se connecter.", Toast.LENGTH_LONG).show();
    }
}

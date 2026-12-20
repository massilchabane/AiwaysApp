package net.openaiways.aiwaysapp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Profil latéral stylisé de l'Aiways U5, bleu électrique.
 * Dessin vectoriel au Canvas (aucune ressource image) — s'adapte à la largeur.
 * Deux témoins lumineux : connexion (point) et "verrouillé" (halo).
 */
public class CarView extends View {

    private static final int BLUE       = Color.parseColor("#1E6BFF"); // bleu électrique
    private static final int BLUE_HI    = Color.parseColor("#4F97FF");
    private static final int BLUE_DARK  = Color.parseColor("#0B3A9E");
    private static final int GLASS      = Color.parseColor("#0E1830");
    private static final int GLASS_HI   = Color.parseColor("#2B4A7A");
    private static final int TIRE       = Color.parseColor("#0A0D14");
    private static final int RIM        = Color.parseColor("#C4D2E8");
    private static final int GROUND     = Color.parseColor("#0A0D14");

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean connected = false;
    private boolean locked = true;

    public CarView(Context c) { super(c); }

    public void setConnected(boolean b) { if (connected != b) { connected = b; invalidate(); } }
    public void setLocked(boolean b)    { if (locked != b)    { locked = b;    invalidate(); } }

    @Override
    protected void onMeasure(int w, int h) {
        int width = resolveSize(600, w);
        int height = (int) (width * 0.46f);   // ratio profil
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas cv) {
        float W = getWidth(), H = getHeight();
        float m = W * 0.06f;               // marge
        float cw = W - 2 * m;              // largeur voiture
        float baseY = H * 0.80f;           // ligne de sol (bas des roues)

        // --- halo au sol (bleu quand connecté) ---
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(W / 2f, baseY, cw * 0.6f,
                new int[]{ (connected ? BLUE : GROUND), Color.TRANSPARENT },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP));
        p.setAlpha(connected ? 70 : 40);
        cv.drawOval(new RectF(m, baseY - H * 0.08f, W - m, baseY + H * 0.10f), p);
        p.setAlpha(255);
        p.setShader(null);

        // géométrie roues
        float wheelR = cw * 0.105f;
        float frontX = m + cw * 0.225f;
        float rearX  = m + cw * 0.785f;
        float axleY  = baseY - wheelR;

        // --- carrosserie (profil SUV coupé U5) ---
        float bodyTop = axleY - wheelR * 2.15f;     // haut du capot
        float roofTop = bodyTop - cw * 0.14f;       // haut du toit
        float bodyBot = axleY + wheelR * 0.35f;

        Path body = new Path();
        body.moveTo(m + cw * 0.02f, bodyBot);                           // bas avant
        body.lineTo(m + cw * 0.02f, axleY - wheelR * 0.15f);            // nez
        body.quadTo(m + cw * 0.015f, bodyTop + cw * 0.015f, m + cw * 0.09f, bodyTop); // capot avant arrondi
        body.lineTo(m + cw * 0.30f, bodyTop - cw * 0.01f);             // capot
        body.quadTo(m + cw * 0.37f, roofTop + cw * 0.015f, m + cw * 0.46f, roofTop); // montant A -> toit
        body.lineTo(m + cw * 0.68f, roofTop);                          // toit
        body.quadTo(m + cw * 0.86f, roofTop + cw * 0.02f, m + cw * 0.90f, bodyTop + cw * 0.02f); // hayon arrière
        body.quadTo(m + cw * 0.99f, bodyTop + cw * 0.03f, m + cw * 0.985f, axleY - wheelR * 0.1f);
        body.lineTo(m + cw * 0.985f, bodyBot);                         // bas arrière
        body.close();

        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, roofTop, 0, bodyBot,
                new int[]{ BLUE_HI, BLUE, BLUE_DARK }, new float[]{ 0f, 0.5f, 1f },
                Shader.TileMode.CLAMP));
        cv.drawPath(body, p);
        p.setShader(null);

        // reflet supérieur
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, cw * 0.006f));
        p.setColor(BLUE_HI);
        p.setAlpha(150);
        Path shine = new Path();
        shine.moveTo(m + cw * 0.30f, bodyTop - cw * 0.008f);
        shine.quadTo(m + cw * 0.37f, roofTop + cw * 0.02f, m + cw * 0.46f, roofTop + cw * 0.004f);
        shine.lineTo(m + cw * 0.67f, roofTop + cw * 0.004f);
        cv.drawPath(shine, p);
        p.setAlpha(255);

        // --- vitres ---
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, roofTop, 0, bodyTop,
                new int[]{ GLASS_HI, GLASS }, Shader.TileMode.CLAMP));
        Path glass = new Path();
        glass.moveTo(m + cw * 0.345f, bodyTop - cw * 0.004f);
        glass.quadTo(m + cw * 0.39f, roofTop + cw * 0.028f, m + cw * 0.455f, roofTop + cw * 0.018f);
        glass.lineTo(m + cw * 0.66f, roofTop + cw * 0.018f);
        glass.quadTo(m + cw * 0.73f, roofTop + cw * 0.03f, m + cw * 0.755f, bodyTop - cw * 0.004f);
        glass.close();
        cv.drawPath(glass, p);
        p.setShader(null);
        // montant B
        p.setColor(BLUE_DARK);
        p.setStrokeWidth(Math.max(3f, cw * 0.012f));
        p.setStyle(Paint.Style.STROKE);
        cv.drawLine(m + cw * 0.55f, roofTop + cw * 0.02f, m + cw * 0.55f, bodyTop - cw * 0.01f, p);

        // --- poignée + ligne de caisse ---
        p.setColor(BLUE_DARK);
        p.setStrokeWidth(Math.max(2f, cw * 0.007f));
        cv.drawLine(m + cw * 0.10f, axleY - wheelR * 0.2f, m + cw * 0.92f, axleY - wheelR * 0.2f, p);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(3f, cw * 0.011f));
        p.setColor(BLUE_HI);
        cv.drawLine(m + cw * 0.60f, bodyTop + cw * 0.03f, m + cw * 0.66f, bodyTop + cw * 0.03f, p);
        p.setStrokeCap(Paint.Cap.BUTT);

        // --- phares (jaune quand déverrouillé) ---
        p.setStyle(Paint.Style.FILL);
        p.setColor(locked ? Color.parseColor("#1B2740") : Color.parseColor("#FFD24A"));
        cv.drawRoundRect(new RectF(m + cw * 0.015f, axleY - wheelR * 0.9f,
                m + cw * 0.05f, axleY - wheelR * 0.5f), 4, 4, p);
        // feu arrière
        p.setColor(Color.parseColor("#FF3B46"));
        cv.drawRoundRect(new RectF(m + cw * 0.955f, axleY - wheelR * 0.95f,
                m + cw * 0.985f, axleY - wheelR * 0.45f), 4, 4, p);

        // --- roues ---
        drawWheel(cv, frontX, axleY, wheelR);
        drawWheel(cv, rearX,  axleY, wheelR);
    }

    private void drawWheel(Canvas cv, float cx, float cy, float r) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(TIRE);
        cv.drawCircle(cx, cy, r, p);
        p.setColor(RIM);
        cv.drawCircle(cx, cy, r * 0.52f, p);
        p.setColor(TIRE);
        cv.drawCircle(cx, cy, r * 0.16f, p);
        // rayons
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, r * 0.08f));
        p.setColor(Color.parseColor("#8A9BBA"));
        for (int i = 0; i < 5; i++) {
            double a = Math.PI * 2 * i / 5;
            cv.drawLine(cx, cy, cx + (float) Math.cos(a) * r * 0.5f,
                    cy + (float) Math.sin(a) * r * 0.5f, p);
        }
    }
}

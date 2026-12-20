package net.openaiways.aiwaysapp;

import android.content.Context;
import android.content.SharedPreferences;

/** Préférences persistantes : voiture mémorisée (MAC/nom) + réglages clim. */
public final class Store {
    private final SharedPreferences sp;

    public Store(Context ctx) {
        sp = ctx.getApplicationContext().getSharedPreferences("aiways", Context.MODE_PRIVATE);
    }

    // --- voiture mémorisée (pour éviter un re-scan à chaque commande) ---
    public String carMac()  { return sp.getString("car_mac", null); }
    public String carName() { return sp.getString("car_name", null); }
    public void saveCar(String mac, String name) {
        sp.edit().putString("car_mac", mac).putString("car_name", name).apply();
    }
    public void forgetCar() { sp.edit().remove("car_mac").remove("car_name").apply(); }

    // --- réglages clim mémorisés ---
    public int temp()      { return sp.getInt("clim_temp", 215); }   // x10
    public void setTemp(int t)      { sp.edit().putInt("clim_temp", t).apply(); }
    public int fan()       { return sp.getInt("clim_fan", 3); }
    public void setFan(int f)       { sp.edit().putInt("clim_fan", f).apply(); }
}

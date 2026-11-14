package com.sibitv.admin;

import android.content.*;
import java.security.SecureRandom;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

final class Credentials {
    static final int PORT = 8191;
    static synchronized String get(Context context, String key) {
        var prefs = context.getSharedPreferences("server", Context.MODE_PRIVATE);
        if (key.equals("adminPassword") || key.equals("tvPassword")) return sharedPin(prefs);
        String value = prefs.getString(key, null);
        if (value == null) { value = random(); prefs.edit().putString(key, value).commit(); }
        return value;
    }
    private static String sharedPin(SharedPreferences prefs) {
        String pin = prefs.getString("accessPin", null);
        if (!isPin(pin)) {
            String admin = prefs.getString("adminPassword", null), tv = prefs.getString("tvPassword", null);
            pin = isPin(admin) ? admin : isPin(tv) ? tv : password();
        }
        if (!pin.equals(prefs.getString("accessPin", null)) || !pin.equals(prefs.getString("adminPassword", null)) || !pin.equals(prefs.getString("tvPassword", null))) writePin(prefs, pin);
        return pin;
    }
    static synchronized void setPin(Context context, String pin) {
        if (!isPin(pin)) throw new IllegalArgumentException("Use exactly 4 digits");
        writePin(context.getSharedPreferences("server", Context.MODE_PRIVATE), pin);
    }
    private static void writePin(SharedPreferences prefs, String pin) {
        prefs.edit().putString("accessPin", pin).putString("adminPassword", pin).putString("tvPassword", pin)
            .putString("session", random()).putString("watchSession", random()).commit();
    }
    static boolean isPin(String value) { return value != null && value.matches("[0-9]{4}"); }
    static String password() { return String.format(java.util.Locale.ROOT, "%04d", new SecureRandom().nextInt(10000)); }
    static String random() {
        byte[] bytes = new byte[18]; new SecureRandom().nextBytes(bytes);
        StringBuilder s = new StringBuilder(); for (byte b : bytes) s.append(String.format("%02x", b)); return s.toString();
    }
    static boolean equal(String a, String b) {
        return a != null && b != null && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}

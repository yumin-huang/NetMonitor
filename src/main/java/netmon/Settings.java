package netmon;

import java.io.*;
import java.util.*;

/** 使用者設定，存於 ~/.netmonitor/settings.properties */
public final class Settings {
    private static final File FILE = new File(Util.dataDir(), "settings.properties");
    private static final Properties P = new Properties();

    static {
        try (Reader r = new InputStreamReader(new FileInputStream(FILE), "UTF-8")) { P.load(r); } catch (Exception ignored) {}
    }

    private Settings() {}

    public static String get(String k, String def) { return P.getProperty(k, def); }
    public static int getInt(String k, int def) { try { return Integer.parseInt(P.getProperty(k)); } catch (Exception e) { return def; } }
    public static double getDouble(String k, double def) { try { return Double.parseDouble(P.getProperty(k)); } catch (Exception e) { return def; } }
    public static boolean getBool(String k, boolean def) { String v = P.getProperty(k); return v == null ? def : Boolean.parseBoolean(v); }

    public static void set(String k, Object v) { P.setProperty(k, String.valueOf(v)); save(); }

    public static synchronized void save() {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(FILE), "UTF-8")) { P.store(w, "NetMonitor settings"); } catch (Exception ignored) {}
    }

    // ---- 常用設定 ----
    public static List<String> pingTargets() {
        String s = get("ping.targets", "閘道,1.1.1.1,8.8.8.8");
        List<String> l = new ArrayList<>();
        for (String x : s.split(",")) if (!x.trim().isEmpty()) l.add(x.trim());
        return l;
    }
    public static String pingMethod() { return get("ping.method", "ICMP"); }
    public static int pingIntervalMs() { return getInt("ping.interval", 1000); }
    public static int statsWindow() { return getInt("ping.window", 60); }
    public static boolean geoOnline() { return getBool("geo.online", true); }
    public static boolean captureAuto() { return getBool("capture.auto", true); }
    public static double alertLatency() { return getDouble("alert.latency", 150); }
    public static double alertLoss() { return getDouble("alert.loss", 5); }
    public static double alertJitter() { return getDouble("alert.jitter", 30); }
    public static boolean alertNotify() { return getBool("alert.notify", true); }
    public static boolean darkTheme() { return getBool("ui.dark", true); }
    public static boolean minimizeToTray() { return getBool("ui.tray", true); }
}

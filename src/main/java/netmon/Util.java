package netmon;

import java.io.*;
import java.net.InetAddress;
import java.nio.charset.Charset;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** 共用工具：作業系統偵測、執行系統指令、格式化。 */
public final class Util {
    private Util() {}

    public enum OS { WINDOWS, MAC, LINUX, OTHER }
    public static final OS OS_TYPE = detectOs();

    private static OS detectOs() {
        String n = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (n.contains("win")) return OS.WINDOWS;
        if (n.contains("mac") || n.contains("darwin")) return OS.MAC;
        if (n.contains("nux") || n.contains("nix") || n.contains("bsd")) return OS.LINUX;
        return OS.OTHER;
    }

    public static boolean isWindows() { return OS_TYPE == OS.WINDOWS; }
    public static boolean isMac() { return OS_TYPE == OS.MAC; }
    public static boolean isLinux() { return OS_TYPE == OS.LINUX; }

    /** 主控台輸出所用的字元編碼（中文 Windows 為 MS950）。 */
    public static Charset consoleCharset() {
        for (String key : new String[]{"sun.stdout.encoding", "native.encoding"}) {
            String e = System.getProperty(key);
            if (e != null) {
                try { return Charset.forName(e); } catch (Exception ignored) {}
            }
        }
        return Charset.defaultCharset();
    }

    /** 執行指令並回傳所有輸出行；逾時則強制結束。失敗回傳空清單。 */
    public static List<String> run(int timeoutMs, String... cmd) {
        List<String> out = Collections.synchronizedList(new ArrayList<>());
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            Thread reader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), consoleCharset()))) {
                    String line;
                    while ((line = br.readLine()) != null) out.add(line);
                } catch (IOException ignored) {}
            }, "cmd-reader");
            reader.setDaemon(true);
            reader.start();
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) p.destroyForcibly();
            reader.join(500);
        } catch (Exception e) {
            return new ArrayList<>();
        }
        synchronized (out) { return new ArrayList<>(out); }
    }

    /** 以串流方式執行指令（例如 traceroute），每一行輸出呼叫一次 consumer。 */
    public static Process runStreaming(Consumer<String> onLine, Runnable onDone, String... cmd) throws IOException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        Thread t = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), consoleCharset()))) {
                String line;
                while ((line = br.readLine()) != null) onLine.accept(line);
            } catch (IOException ignored) {
            } finally {
                if (onDone != null) onDone.run();
            }
        }, "stream-reader");
        t.setDaemon(true);
        t.start();
        return p;
    }

    public static List<String> readLines(String path) {
        try { return Files.readAllLines(Paths.get(path)); } catch (Exception e) { return new ArrayList<>(); }
    }

    /** 資料目錄 ~/.netmonitor */
    public static File dataDir() {
        File d = new File(System.getProperty("user.home"), ".netmonitor");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    // ---------- 格式化 ----------
    public static String formatBytes(double b) {
        if (Double.isNaN(b)) return "-";
        String[] u = {"B", "KB", "MB", "GB", "TB", "PB"};
        int i = 0;
        while (Math.abs(b) >= 1024 && i < u.length - 1) { b /= 1024; i++; }
        return (i == 0 ? String.format("%.0f", b) : String.format("%.2f", b)) + " " + u[i];
    }

    public static String formatRate(double bytesPerSec) {
        return formatBytes(bytesPerSec) + "/s";
    }

    public static String formatBits(double bytesPerSec) {
        double bits = bytesPerSec * 8;
        String[] u = {"bps", "Kbps", "Mbps", "Gbps"};
        int i = 0;
        while (bits >= 1000 && i < u.length - 1) { bits /= 1000; i++; }
        return String.format("%.2f %s", bits, u[i]);
    }

    public static String formatMs(double ms) {
        if (Double.isNaN(ms)) return "-";
        return ms < 10 ? String.format("%.2f ms", ms) : String.format("%.1f ms", ms);
    }

    private static final ThreadLocal<SimpleDateFormat> TIME_FMT =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("yyyy-MM-dd HH:mm:ss"));
    private static final ThreadLocal<SimpleDateFormat> CLOCK_FMT =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("HH:mm:ss"));

    public static String formatTime(long epochMs) { return epochMs <= 0 ? "-" : TIME_FMT.get().format(new Date(epochMs)); }
    public static String clock() { return CLOCK_FMT.get().format(new Date()); }

    public static String formatDuration(long ms) {
        long s = ms / 1000;
        return String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
    }

    // ---------- IP 判斷 ----------
    /** 是否為私有 / 本機 / 保留位址（不需查詢地理位置的位址）。不會觸發 DNS 查詢。 */
    public static boolean isPrivateOrLocal(String ip) {
        if (ip == null || ip.isEmpty() || ip.equals("*") || !looksLikeIp(ip)) return true;
        try {
            InetAddress a = InetAddress.getByName(ip);
            if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                    || a.isSiteLocalAddress() || a.isMulticastAddress()) return true;
            byte[] b = a.getAddress();
            if (b.length == 4) {
                int b0 = b[0] & 0xff, b1 = b[1] & 0xff;
                if (b0 == 100 && b1 >= 64 && b1 <= 127) return true; // CGNAT
                if (b0 == 0 || b0 >= 240) return true;
            } else if (b.length == 16) {
                if ((b[0] & 0xfe) == 0xfc) return true; // ULA fc00::/7
            }
            return false;
        } catch (Exception e) {
            return true;
        }
    }

    public static boolean looksLikeIp(String s) {
        if (s == null) return false;
        return s.matches("\\d{1,3}(\\.\\d{1,3}){3}") || (s.contains(":") && s.matches("[0-9a-fA-F:.%]+"));
    }

    /** 將 ::ffff:1.2.3.4 之類的位址正規化為 IPv4。 */
    public static String normalizeIp(String ip) {
        if (ip == null) return "";
        if (ip.startsWith("[") && ip.endsWith("]")) ip = ip.substring(1, ip.length() - 1);
        if (ip.toLowerCase(Locale.ROOT).startsWith("::ffff:") && ip.indexOf('.') > 0) ip = ip.substring(7);
        int pct = ip.indexOf('%');
        if (pct > 0) ip = ip.substring(0, pct);
        return ip;
    }

    public static String csvEscape(Object o) {
        String s = o == null ? "" : o.toString();
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) s = "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }
}

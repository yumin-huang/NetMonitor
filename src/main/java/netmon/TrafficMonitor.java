package netmon;

import java.io.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 讀取各網路介面的累計收發位元組數。
 * Linux: /proc/net/dev；macOS: netstat -ibn；Windows: PowerShell Get-NetAdapterStatistics（失敗時改用 netstat -e）。
 */
public class TrafficMonitor {
    /** 介面名稱 -> {接收位元組, 傳送位元組} */
    private volatile Map<String, long[]> winLatest = new ConcurrentHashMap<>();
    private volatile boolean winPsAlive = false;
    private volatile long winLastUpdate = 0;
    private Process psProcess;

    public TrafficMonitor() {
        if (Util.isWindows() && netmon.win.WinNative.interfaces() == null) startWindowsPowerShell();
    }

    public static boolean isLoopback(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals("lo") || n.startsWith("lo0") || n.contains("loopback");
    }

    /** 是否計入「總流量」（排除迴路與虛擬介面，避免 VPN/容器重複計算）。 */
    public static boolean countInTotal(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return !(isLoopback(name) || n.startsWith("veth") || n.startsWith("docker") || n.startsWith("br-")
                || n.startsWith("virbr") || n.startsWith("utun") || n.startsWith("awdl") || n.startsWith("llw")
                || n.startsWith("bridge") || n.startsWith("anpi") || n.startsWith("gif") || n.startsWith("stf"));
    }

    /** 最近一次原生讀取的網卡詳細資訊（Windows）。 */
    public volatile List<netmon.win.WinNative.IfStat> lastWinStats = null;

    /** 讀取目前各介面的累計計數器：名稱 -> {接收, 傳送, 是否計入總量(1/0)} */
    public Map<String, long[]> read() {
        Map<String, long[]> m = readRaw();
        for (Map.Entry<String, long[]> e : m.entrySet()) {
            long[] v = e.getValue();
            if (v.length == 2) e.setValue(new long[]{v[0], v[1], countInTotal(e.getKey()) ? 1 : 0});
        }
        return m;
    }

    private Map<String, long[]> readRaw() {
        switch (Util.OS_TYPE) {
            case LINUX: return readLinux();
            case MAC: return readMac();
            case WINDOWS: return readWindows();
            default: return readLinux();
        }
    }

    private Map<String, long[]> readLinux() {
        Map<String, long[]> m = new LinkedHashMap<>();
        for (String line : Util.readLines("/proc/net/dev")) {
            int c = line.indexOf(':');
            if (c < 0) continue;
            String name = line.substring(0, c).trim();
            String[] f = line.substring(c + 1).trim().split("\\s+");
            if (f.length < 9) continue;
            try {
                m.put(name, new long[]{Long.parseLong(f[0]), Long.parseLong(f[8])});
            } catch (NumberFormatException ignored) {}
        }
        return m;
    }

    private Map<String, long[]> readMac() {
        Map<String, long[]> m = new LinkedHashMap<>();
        // 欄位: Name Mtu Network Address Ipkts Ierrs Ibytes Opkts Oerrs Obytes Coll
        for (String line : Util.run(3000, "netstat", "-ibn")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 10 || !f[2].startsWith("<Link")) continue;
            try {
                long coll = Long.parseLong(f[f.length - 1]);
                long obytes = Long.parseLong(f[f.length - 2]);
                long ibytes = Long.parseLong(f[f.length - 5]);
                if (coll < 0) continue;
                String name = f[0].replace("*", "");
                if (!m.containsKey(name)) m.put(name, new long[]{ibytes, obytes});
            } catch (NumberFormatException ignored) {}
        }
        return m;
    }

    // ---------- Windows ----------
    private void startWindowsPowerShell() {
        String script = "$ErrorActionPreference='SilentlyContinue';"
                + "[Console]::OutputEncoding=[Text.Encoding]::UTF8;"
                + "while($true){Get-NetAdapterStatistics|ForEach-Object{'IF|'+$_.Name+'|'+$_.ReceivedBytes+'|'+$_.SentBytes};"
                + "'END';Start-Sleep -Milliseconds 800}";
        try {
            psProcess = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script)
                    .redirectErrorStream(true).start();
            winPsAlive = true;
            Thread t = new Thread(() -> {
                Map<String, long[]> tmp = new LinkedHashMap<>();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(psProcess.getInputStream(), "UTF-8"))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        line = line.trim();
                        if (line.startsWith("IF|")) {
                            String[] f = line.split("\\|");
                            if (f.length >= 4) {
                                try { tmp.put(f[1], new long[]{Long.parseLong(f[2]), Long.parseLong(f[3])}); }
                                catch (NumberFormatException ignored) {}
                            }
                        } else if (line.equals("END")) {
                            if (!tmp.isEmpty()) {
                                winLatest = new ConcurrentHashMap<>(tmp);
                                winLastUpdate = System.currentTimeMillis();
                            }
                            tmp = new LinkedHashMap<>();
                        }
                    }
                } catch (IOException ignored) {}
                winPsAlive = false;
            }, "ps-traffic");
            t.setDaemon(true);
            t.start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> { if (psProcess != null) psProcess.destroyForcibly(); }));
        } catch (IOException e) {
            winPsAlive = false;
        }
    }

    private final long startTime = System.currentTimeMillis();

    private Map<String, long[]> readWindows() {
        List<netmon.win.WinNative.IfStat> st = netmon.win.WinNative.interfaces();
        if (st != null && !st.isEmpty()) {
            lastWinStats = st;
            Map<String, long[]> m = new LinkedHashMap<>();
            for (netmon.win.WinNative.IfStat s : st) {
                if (s.type == 24) continue; // 迴路
                if (!s.hardware && s.rx == 0 && s.tx == 0) continue;
                String name = s.alias == null || s.alias.isEmpty() ? s.description : s.alias;
                if (m.containsKey(name)) name = name + " #" + s.index;
                m.put(name, new long[]{s.rx, s.tx, s.hardware ? 1 : 0});
            }
            if (!m.isEmpty()) return m;
        }
        boolean psFresh = System.currentTimeMillis() - winLastUpdate < 5000;
        if (psFresh && !winLatest.isEmpty()) return new LinkedHashMap<>(winLatest);
        // PowerShell 剛啟動時給它幾秒鐘
        if (winPsAlive && System.currentTimeMillis() - startTime < 8000) return new LinkedHashMap<>();
        // 退回 netstat -e（所有介面合計）
        Map<String, long[]> m = new LinkedHashMap<>();
        for (String line : Util.run(3000, "netstat", "-e")) {
            String[] f = line.trim().split("\\s+");
            if (f.length >= 3) {
                try {
                    long rx = Long.parseLong(f[f.length - 2]);
                    long tx = Long.parseLong(f[f.length - 1]);
                    m.put("所有介面", new long[]{rx, tx});
                    break; // 第一列有兩個數字的就是「位元組」列
                } catch (NumberFormatException ignored) {}
            }
        }
        return m;
    }
}

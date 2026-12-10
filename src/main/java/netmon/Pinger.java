package netmon;

import java.net.*;
import java.util.*;
import java.util.regex.*;

/** 單次延遲探測：系統 ping（ICMP）或 TCP 連線時間。回傳毫秒，失敗回傳 NaN。 */
public final class Pinger {
    private Pinger() {}

    private static final Pattern TIME = Pattern.compile("[=<]\\s*([0-9]+(?:[.,][0-9]+)?)\\s*ms", Pattern.CASE_INSENSITIVE);
    private static volatile Boolean icmpAvailable = null;

    /** method: "ICMP" 或 "TCP:443" 之類 */
    public static double probe(String host, String method, int timeoutMs) {
        if (method != null && method.toUpperCase(Locale.ROOT).startsWith("TCP")) {
            int port = 443;
            int c = method.indexOf(':');
            if (c > 0) { try { port = Integer.parseInt(method.substring(c + 1).trim()); } catch (Exception ignored) {} }
            return tcpProbe(host, port, timeoutMs);
        }
        if (Boolean.FALSE.equals(icmpAvailable)) return tcpProbe(host, 443, timeoutMs);
        double r = icmpProbe(host, timeoutMs);
        return r;
    }

    /** 解析 ping 指令輸出（支援英文、繁中、簡中 Windows 與 Linux/macOS），回傳毫秒；沒有回覆回傳 NaN。 */
    public static double parsePingOutput(List<String> out) {
        for (String line : out) {
            String l = line.toLowerCase(Locale.ROOT);
            boolean exceeded = l.contains("exceeded") || l.contains("expired") || l.contains("過期") || l.contains("过期");
            if (exceeded) continue;
            if (l.contains("ttl") || l.contains("icmp_seq") || l.contains("bytes from")) {
                Matcher m = TIME.matcher(line);
                if (m.find()) {
                    double v = Double.parseDouble(m.group(1).replace(',', '.'));
                    return line.contains("<") && v <= 1 ? 0.5 : v;
                }
            }
        }
        return Double.NaN;
    }

    public static double tcpProbe(String host, int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            InetAddress addr = InetAddress.getByName(host); // DNS 時間不計入
            long t0 = System.nanoTime();
            s.connect(new InetSocketAddress(addr, port), timeoutMs);
            return (System.nanoTime() - t0) / 1e6;
        } catch (ConnectException e) {
            // 對方回 RST 也代表封包有到，仍可計算往返時間——但無法取得時間，視為遺失
            return Double.NaN;
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    public static double icmpProbe(String host, int timeoutMs) {
        if (netmon.win.WinNative.available()) {
            try {
                InetAddress a = InetAddress.getByName(host);
                netmon.win.WinNative.EchoResult r = netmon.win.WinNative.icmpEcho(a, 0, timeoutMs);
                if (r != null) return r.reached() ? r.rtt : Double.NaN;
            } catch (Exception e) {
                return Double.NaN; // 無法解析主機名稱
            }
        }
        String[] cmd;
        switch (Util.OS_TYPE) {
            case WINDOWS: cmd = new String[]{"ping", "-n", "1", "-w", String.valueOf(timeoutMs), host}; break;
            case MAC: cmd = new String[]{"ping", "-c", "1", "-W", String.valueOf(timeoutMs), host}; break;
            default: cmd = new String[]{"ping", "-c", "1", "-W", String.valueOf(Math.max(1, timeoutMs / 1000)), host};
        }
        List<String> out = Util.run(timeoutMs + 3000, cmd);
        if (out.isEmpty()) {
            // 系統沒有 ping 指令（或無權限）→ 之後改用 TCP
            if (icmpAvailable == null) icmpAvailable = false;
            return tcpProbe(host, 443, timeoutMs);
        }
        double parsed = parsePingOutput(out);
        if (!Double.isNaN(parsed)) { icmpAvailable = true; return parsed; }
        String all = String.join("\n", out).toLowerCase(Locale.ROOT);
        if (all.contains("operation not permitted") || all.contains("permission denied") || all.contains("not found")) {
            icmpAvailable = false;
            return tcpProbe(host, 443, timeoutMs);
        }
        icmpAvailable = true;
        return Double.NaN;
    }
}

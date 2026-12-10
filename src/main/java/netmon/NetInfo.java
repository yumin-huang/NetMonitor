package netmon;

import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.*;

/** 本機網路資訊：預設閘道、DNS 伺服器、Wi-Fi 狀態、ARP 表、公網 IP。 */
public final class NetInfo {
    private NetInfo() {}

    private static volatile String cachedGateway;
    private static volatile long gatewayTime;

    public static String defaultGateway() {
        if (cachedGateway != null && System.currentTimeMillis() - gatewayTime < 60000) return cachedGateway;
        String gw = null;
        try {
            switch (Util.OS_TYPE) {
                case WINDOWS:
                    gw = parseRoutePrint(Util.run(5000, "route", "print", "-4", "0.0.0.0"));
                    break;
                case MAC:
                    for (String line : Util.run(4000, "route", "-n", "get", "default")) {
                        line = line.trim();
                        if (line.startsWith("gateway:")) gw = line.substring(8).trim();
                    }
                    break;
                default:
                    for (String line : Util.readLines("/proc/net/route")) {
                        String[] f = line.trim().split("\\s+");
                        if (f.length > 2 && f[1].equals("00000000") && !f[2].equals("00000000")) {
                            gw = ConnectionScanner.hexToIp(f[2]);
                            break;
                        }
                    }
            }
        } catch (Exception ignored) {}
        cachedGateway = gw;
        gatewayTime = System.currentTimeMillis();
        return gw;
    }

    /** 解析 Windows「route print」：取 metric 最小的預設路由閘道。 */
    public static String parseRoutePrint(List<String> lines) {
        String gw = null;
        int bestMetric = Integer.MAX_VALUE;
        for (String line : lines) {
            String[] f = line.trim().split("\\s+");
            if (f.length >= 5 && f[0].equals("0.0.0.0") && f[1].equals("0.0.0.0") && Util.looksLikeIp(f[2])) {
                int metric = Integer.MAX_VALUE;
                try { metric = Integer.parseInt(f[4]); } catch (Exception ignored) {}
                if (metric < bestMetric) { bestMetric = metric; gw = f[2]; }
            }
        }
        return gw;
    }

    public static List<String> dnsServers() {
        LinkedHashSet<String> s = new LinkedHashSet<>();
        Pattern ip = Pattern.compile("(\\d{1,3}(?:\\.\\d{1,3}){3}|[0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{0,4}){2,7})");
        switch (Util.OS_TYPE) {
            case WINDOWS: {
                for (String line : Util.run(10000, "powershell", "-NoProfile", "-NonInteractive", "-Command",
                        "Get-DnsClientServerAddress | ForEach-Object { $_.ServerAddresses }")) {
                    String t = line.trim();
                    if (Util.looksLikeIp(t) && !t.startsWith("fec0:")) s.add(t);
                }
                if (s.isEmpty()) {
                    boolean inDns = false;
                    for (String line : Util.run(8000, "ipconfig", "/all")) {
                        if (line.contains("DNS") && line.contains(":")) {
                            Matcher m = ip.matcher(line.substring(line.indexOf(':') + 1));
                            if (m.find()) { s.add(m.group(1)); inDns = true; continue; }
                        }
                        if (inDns && line.trim().matches("[0-9a-fA-F.:]+")) s.add(line.trim());
                        else inDns = false;
                    }
                }
                break;
            }
            case MAC:
                for (String line : Util.run(5000, "scutil", "--dns")) {
                    if (line.trim().startsWith("nameserver[")) s.add(line.substring(line.indexOf(':') + 1).trim());
                }
                break;
            default:
                for (String line : Util.readLines("/etc/resolv.conf")) {
                    String t = line.trim();
                    if (t.startsWith("nameserver")) s.add(t.substring(10).trim());
                }
        }
        return new ArrayList<>(s);
    }

    /** Wi-Fi 資訊。raw 為原始欄位；signal 為訊號強度百分比（-1 表示未知）。 */
    public static final class WifiInfo {
        public final LinkedHashMap<String, String> raw = new LinkedHashMap<>();
        public int signal = -1;
        public String ssid = "", channel = "", radio = "", rxRate = "", txRate = "", band = "";
        public boolean connected;
    }

    public static WifiInfo wifiInfo() {
        WifiInfo w = new WifiInfo();
        if (Util.isWindows()) {
            return parseNetshWlan(Util.run(6000, "netsh", "wlan", "show", "interfaces"));
        } else if (Util.isLinux()) {
            List<String> l = Util.readLines("/proc/net/wireless");
            for (int i = 2; i < l.size(); i++) {
                String[] f = l.get(i).trim().split("\\s+");
                if (f.length >= 4) {
                    w.raw.put("介面", f[0].replace(":", ""));
                    try {
                        double q = Double.parseDouble(f[2].replace(".", ""));
                        w.signal = (int) Math.min(100, q * 100 / 70);
                        w.raw.put("連線品質", f[2]);
                        w.raw.put("訊號 (dBm)", f[3]);
                    } catch (Exception ignored) {}
                    w.connected = true;
                }
            }
        }
        return w;
    }

    /** 解析「netsh wlan show interfaces」（支援中英文）。 */
    public static WifiInfo parseNetshWlan(List<String> lines) {
        WifiInfo w = new WifiInfo();
        for (String line : lines) {
                int c = line.indexOf(" : ");
                if (c < 0) continue;
                String k = line.substring(0, c).trim(), v = line.substring(c + 3).trim();
                if (w.raw.containsKey(k)) continue;
                w.raw.put(k, v);
                String kl = k.toLowerCase(Locale.ROOT);
                if (v.endsWith("%")) { try { w.signal = Integer.parseInt(v.replace("%", "").trim()); } catch (Exception ignored) {} }
                if (kl.equals("ssid")) w.ssid = v;
                if (kl.contains("channel") || k.contains("通道") || k.contains("频道") || k.contains("頻道")) w.channel = v;
                if (v.startsWith("802.11")) w.radio = v;
                if (kl.contains("band") || k.contains("頻帶") || k.contains("频带")) w.band = v;
                if (kl.contains("receive rate") || k.contains("接收速率")) w.rxRate = v;
                if (kl.contains("transmit rate") || k.contains("傳輸速率") || k.contains("传输速率")) w.txRate = v;
        }
        w.connected = !w.ssid.isEmpty();
        return w;
    }

    public static final class ArpEntry {
        public final String ip, mac, iface;
        ArpEntry(String ip, String mac, String iface) { this.ip = ip; this.mac = mac.toUpperCase(Locale.ROOT).replace('-', ':'); this.iface = iface; }
    }

    public static List<ArpEntry> arpTable() {
        List<ArpEntry> list = new ArrayList<>();
        if (Util.isLinux()) {
            List<String> l = Util.readLines("/proc/net/arp");
            for (int i = 1; i < l.size(); i++) {
                String[] f = l.get(i).trim().split("\\s+");
                if (f.length >= 6 && !f[3].equals("00:00:00:00:00:00")) list.add(new ArpEntry(f[0], f[3], f[5]));
            }
            return list;
        }
        return parseArp(Util.run(6000, "arp", "-a"));
    }

    /** 解析「arp -a」（Windows / macOS 格式）。 */
    public static List<ArpEntry> parseArp(List<String> lines) {
        List<ArpEntry> list = new ArrayList<>();
        Pattern p = Pattern.compile("(\\d{1,3}(?:\\.\\d{1,3}){3})\\)?\\s+(?:at\\s+)?([0-9a-fA-F]{1,2}(?:[:-][0-9a-fA-F]{1,2}){5})");
        String iface = "";
        for (String line : lines) {
            if (line.contains("---")) { iface = line.trim(); continue; }
            Matcher m = p.matcher(line);
            if (m.find()) {
                String mac = m.group(2);
                if (mac.equalsIgnoreCase("ff-ff-ff-ff-ff-ff") || mac.equalsIgnoreCase("ff:ff:ff:ff:ff:ff")) continue;
                if (mac.toLowerCase(Locale.ROOT).startsWith("01-00-5e") || mac.toLowerCase(Locale.ROOT).startsWith("1:0:5e")) continue;
                list.add(new ArpEntry(m.group(1), normalizeMac(mac), iface));
            }
        }
        return list;
    }

    static String normalizeMac(String mac) {
        String[] parts = mac.split("[:-]");
        StringBuilder sb = new StringBuilder();
        for (String s : parts) { if (sb.length() > 0) sb.append(':'); sb.append(s.length() == 1 ? "0" + s : s); }
        return sb.toString();
    }

    /** 查詢本機公網 IP 與其 ISP / 位置。 */
    public static GeoService.GeoInfo publicInfo() {
        try {
            HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
            HttpResponse<String> r = c.send(HttpRequest.newBuilder(URI.create(
                    "http://ip-api.com/json/?fields=status,message,country,countryCode,regionName,city,isp,org,as,lat,lon,query"))
                    .timeout(Duration.ofSeconds(10)).build(), HttpResponse.BodyHandlers.ofString());
            List<Map<String, String>> o = GeoService.MiniJson.parseObjects(r.body());
            if (!o.isEmpty()) return GeoService.fromMap(o.get(0));
        } catch (Exception ignored) {}
        try {
            HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
            String ip = c.send(HttpRequest.newBuilder(URI.create("https://api.ipify.org")).timeout(Duration.ofSeconds(10)).build(),
                    HttpResponse.BodyHandlers.ofString()).body().trim();
            GeoService.GeoInfo g = new GeoService.GeoInfo();
            g.ip = ip; g.ok = false;
            return g;
        } catch (Exception e) {
            return null;
        }
    }

    /** 本機所有啟用中的 IPv4 位址與前綴長度。 */
    public static List<InterfaceAddress> localIpv4() {
        List<InterfaceAddress> out = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    if (ia.getAddress() instanceof Inet4Address) out.add(ia);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** 兩點經緯度距離（公里）。 */
    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371, dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /** 依距離估算光纖中來回的最低延遲（光在光纖約 200,000 km/s，實際路線約為直線的 1.5 倍）。 */
    public static double minRttMs(double km) { return km * 1.5 * 2 / 200_000 * 1000; }
}

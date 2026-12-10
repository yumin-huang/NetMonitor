package netmon;

import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;

/** 掃描區域網路中的裝置：ping + TCP 探測 + ARP + 反向 DNS + 裝置類型推測。 */
public class LanScanner {
    public static class Device {
        public final String ip;
        public volatile String mac = "", hostname = "", vendor = "", guess = "";
        public volatile double rtt = Double.NaN;
        public final Set<Integer> openPorts = new ConcurrentSkipListSet<>();
        public boolean isGateway, isSelf;
        Device(String ip) { this.ip = ip; }

        public boolean randomMac() {
            if (mac.length() < 2) return false;
            char c = Character.toUpperCase(mac.charAt(1));
            return c == '2' || c == '6' || c == 'A' || c == 'E';
        }
    }

    private static final int[] PROBE_PORTS = {80, 443, 445, 22, 62078, 8008, 9100, 554, 5000, 3389, 139, 548, 631, 8009, 8080, 53, 7000};

    /** 計算要掃描的位址範圍（最多 1024 個）。 */
    public static List<String> range(InterfaceAddress ia) {
        byte[] b = ia.getAddress().getAddress();
        int ip = ((b[0] & 0xff) << 24) | ((b[1] & 0xff) << 16) | ((b[2] & 0xff) << 8) | (b[3] & 0xff);
        int prefix = Math.max(22, Math.min(30, ia.getNetworkPrefixLength()));
        int mask = prefix == 0 ? 0 : (int) (0xffffffffL << (32 - prefix));
        int net = ip & mask, bcast = net | ~mask;
        List<String> out = new ArrayList<>();
        for (int a = net + 1; a < bcast; a++)
            out.add(((a >>> 24) & 0xff) + "." + ((a >>> 16) & 0xff) + "." + ((a >>> 8) & 0xff) + "." + (a & 0xff));
        return out;
    }

    public void scan(InterfaceAddress ia, Consumer<Device> onUpdate, IntConsumer progress, AtomicBoolean cancel) {
        List<String> ips = range(ia);
        String self = ia.getAddress().getHostAddress();
        String gw = NetInfo.defaultGateway();
        Map<String, Device> found = new ConcurrentHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(64);
        AtomicInteger done = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (String ip : ips) {
            fs.add(pool.submit(() -> {
                if (cancel.get()) return;
                double rtt = Pinger.icmpProbe(ip, 700);
                boolean alive = !Double.isNaN(rtt);
                Set<Integer> open = new HashSet<>();
                if (!alive) {
                    for (int p : new int[]{80, 443, 445, 62078}) {
                        int r = tcp(ip, p, 250);
                        if (r >= 0) { alive = true; if (r == 1) open.add(p); break; }
                    }
                }
                if (alive || ip.equals(self)) {
                    Device d = new Device(ip);
                    d.rtt = rtt; d.isSelf = ip.equals(self); d.isGateway = ip.equals(gw);
                    d.openPorts.addAll(open);
                    found.put(ip, d);
                    onUpdate.accept(d);
                }
                progress.accept(done.incrementAndGet() * 50 / ips.size());
            }));
        }
        for (Future<?> f : fs) { try { f.get(); } catch (Exception ignored) {} }
        if (cancel.get()) { pool.shutdownNow(); return; }

        // ARP 表（ping 之後系統會記錄 MAC）
        for (NetInfo.ArpEntry e : NetInfo.arpTable()) {
            Device d = found.get(e.ip);
            if (d == null && ips.contains(e.ip)) { d = new Device(e.ip); d.isGateway = e.ip.equals(gw); found.put(e.ip, d); }
            if (d != null) { d.mac = e.mac; onUpdate.accept(d); }
        }
        // 自己的 MAC
        try {
            NetworkInterface ni = NetworkInterface.getByInetAddress(ia.getAddress());
            Device me = found.get(self);
            if (ni != null && me != null && ni.getHardwareAddress() != null) {
                StringBuilder sb = new StringBuilder();
                for (byte x : ni.getHardwareAddress()) { if (sb.length() > 0) sb.append(':'); sb.append(String.format("%02X", x)); }
                me.mac = sb.toString();
            }
        } catch (Exception ignored) {}

        // 連接埠探測 + 反向 DNS
        List<Device> devs = new ArrayList<>(found.values());
        AtomicInteger d2 = new AtomicInteger();
        fs.clear();
        for (Device d : devs) {
            fs.add(pool.submit(() -> {
                if (cancel.get()) return;
                for (int p : PROBE_PORTS) if (tcp(d.ip, p, 400) == 1) d.openPorts.add(p);
                try {
                    String h = InetAddress.getByName(d.ip).getCanonicalHostName();
                    if (!h.equals(d.ip)) d.hostname = h;
                } catch (Exception ignored) {}
                d.guess = guess(d);
                onUpdate.accept(d);
                progress.accept(50 + d2.incrementAndGet() * 45 / Math.max(1, devs.size()));
            }));
        }
        for (Future<?> f : fs) { try { f.get(); } catch (Exception ignored) {} }
        pool.shutdownNow();

        // 廠商查詢（線上，限速每秒 1 次）
        if (Settings.geoOnline()) {
            HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            Map<String, String> cache = new HashMap<>();
            int i = 0;
            for (Device d : devs) {
                if (cancel.get()) break;
                if (d.mac.isEmpty() || d.randomMac()) { if (d.randomMac()) { d.vendor = "（隨機 MAC，多為手機隱私功能）"; onUpdate.accept(d); } continue; }
                String oui = d.mac.substring(0, 8);
                String v = cache.get(oui);
                if (v == null) {
                    try {
                        Thread.sleep(1100);
                        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("https://api.macvendors.com/" + oui))
                                .timeout(Duration.ofSeconds(6)).build(), HttpResponse.BodyHandlers.ofString());
                        v = r.statusCode() == 200 ? r.body().trim() : "";
                    } catch (Exception e) { v = ""; }
                    cache.put(oui, v);
                }
                d.vendor = v;
                d.guess = guess(d);
                onUpdate.accept(d);
                progress.accept(95 + (++i) * 5 / Math.max(1, devs.size()));
            }
        }
        progress.accept(100);
    }

    /** 回傳 1=開啟，0=拒絕（但主機存在），-1=逾時/無回應 */
    static int tcp(String ip, int port, int timeout) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), timeout);
            return 1;
        } catch (ConnectException e) {
            String m = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
            return m.contains("refused") ? 0 : -1;
        } catch (Exception e) {
            return -1;
        }
    }

    static String guess(Device d) {
        Set<Integer> p = d.openPorts;
        String v = d.vendor.toLowerCase(Locale.ROOT);
        if (d.isSelf) return "這台電腦";
        if (d.isGateway) return "路由器 / 閘道";
        if (p.contains(62078) || v.contains("apple") && !p.contains(548)) return v.contains("apple") || p.contains(62078) ? "Apple 裝置（iPhone/iPad/Mac）" : "Apple 裝置";
        if (p.contains(3389) || (p.contains(445) && p.contains(139))) return "Windows 電腦";
        if (p.contains(548)) return "Mac / Apple 檔案分享";
        if (p.contains(8008) || p.contains(8009)) return "Chromecast / Google 裝置";
        if (p.contains(7000)) return "AirPlay 裝置（Apple TV/喇叭）";
        if (p.contains(9100) || p.contains(631)) return "印表機";
        if (p.contains(554)) return "網路攝影機 / NVR";
        if (p.contains(5000) && (v.contains("synology") || p.contains(22))) return "NAS（網路儲存）";
        if (v.contains("samsung") || v.contains("xiaomi") || v.contains("oppo") || v.contains("vivo") || v.contains("huawei")) return "手機 / 平板 / 家電";
        if (v.contains("espressif") || v.contains("tuya") || v.contains("shenzhen")) return "智慧家電（IoT）";
        if (v.contains("nintendo")) return "Nintendo 主機";
        if (v.contains("sony")) return "Sony 裝置（PlayStation/電視）";
        if (v.contains("microsoft")) return "Microsoft 裝置（Xbox/Surface）";
        if (d.randomMac()) return "手機 / 平板（隨機 MAC）";
        if (p.contains(22)) return "Linux / NAS / 伺服器";
        if (p.contains(80) || p.contains(443)) return "有網頁介面的裝置";
        if (p.contains(53)) return "DNS 伺服器 / 路由器";
        return "未知裝置";
    }
}

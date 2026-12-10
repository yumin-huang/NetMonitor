package netmon;

import java.io.*;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/**
 * IP 資訊查詢：反向 DNS（主機名稱）+ 地理位置 / ISP（ip-api.com 免費服務，每分鐘最多 15 次批次查詢）。
 * 結果快取在記憶體並存到 ~/.netmonitor/geo-cache.tsv。
 */
public class GeoService {

    public static final class GeoInfo {
        public String ip, country = "", countryCode = "", region = "", city = "", isp = "", org = "", as = "";
        public double lat = Double.NaN, lon = Double.NaN;
        public boolean ok;

        public String location() {
            StringBuilder sb = new StringBuilder();
            String prev = null;
            for (String s : new String[]{country, region, city}) {
                if (s == null || s.isEmpty() || s.equals(prev)) continue;
                if (sb.length() > 0) sb.append(" / ");
                sb.append(s);
                prev = s;
            }
            return sb.toString();
        }

        public String owner() {
            if (org != null && !org.isEmpty() && !org.equals(isp)) return isp + " (" + org + ")";
            return isp == null ? "" : isp;
        }
    }

    private static final GeoService INSTANCE = new GeoService();
    public static GeoService get() { return INSTANCE; }

    private final Map<String, GeoInfo> geo = new ConcurrentHashMap<>();
    private final Map<String, String> hostnames = new ConcurrentHashMap<>();
    private final Set<String> pendingGeo = ConcurrentHashMap.newKeySet();
    private final Set<String> pendingDns = ConcurrentHashMap.newKeySet();
    private final ExecutorService dnsPool = Executors.newFixedThreadPool(8, r -> {
        Thread t = new Thread(r, "rdns"); t.setDaemon(true); return t;
    });
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private volatile boolean onlineEnabled = true;
    private volatile String lastError = "";
    private final File cacheFile = new File(Util.dataDir(), "geo-cache.tsv");

    private GeoService() {
        loadCache();
        Thread t = new Thread(this::geoLoop, "geo-lookup");
        t.setDaemon(true);
        t.start();
        Runtime.getRuntime().addShutdownHook(new Thread(this::saveCache));
    }

    public void setOnlineEnabled(boolean b) { onlineEnabled = b; }
    public boolean isOnlineEnabled() { return onlineEnabled; }
    public String lastError() { return lastError; }
    public void addListener(Runnable r) { listeners.add(r); }

    /** 取得地理資訊；尚未查詢過會排入佇列，暫時回傳 null。 */
    public GeoInfo geo(String ip) {
        if (ip == null || Util.isPrivateOrLocal(ip)) return null;
        GeoInfo g = geo.get(ip);
        if (g == null && onlineEnabled) pendingGeo.add(ip);
        return g;
    }

    /** 取得反向 DNS 主機名稱；尚未查詢會在背景查詢，暫時回傳 null。 */
    public String hostname(String ip) {
        if (ip == null || ip.isEmpty() || ip.equals("*") || !Util.looksLikeIp(ip)) return null;
        String h = hostnames.get(ip);
        if (h == null && pendingDns.add(ip)) {
            dnsPool.submit(() -> {
                String name;
                try {
                    name = InetAddress.getByName(ip).getCanonicalHostName();
                    if (name.equals(ip)) name = "";
                } catch (Exception e) { name = ""; }
                hostnames.put(ip, name);
                pendingDns.remove(ip);
                fire();
            });
        }
        return h;
    }

    /** 立即（同步）查詢單一 IP 的資訊，給工具頁使用。 */
    public GeoInfo lookupNow(String ip) {
        GeoInfo g = geo.get(ip);
        if (g != null) return g;
        List<GeoInfo> r = queryBatch(Collections.singletonList(ip));
        return r.isEmpty() ? null : r.get(0);
    }

    private void fire() { for (Runnable r : listeners) { try { r.run(); } catch (Exception ignored) {} } }

    private void geoLoop() {
        while (true) {
            try {
                Thread.sleep(4500); // 免費方案限制 15 次/分鐘
                if (!onlineEnabled || pendingGeo.isEmpty()) continue;
                List<String> batch = new ArrayList<>();
                for (String ip : pendingGeo) { batch.add(ip); if (batch.size() >= 100) break; }
                List<GeoInfo> res = queryBatch(batch);
                if (!res.isEmpty()) {
                    batch.forEach(pendingGeo::remove);
                    fire();
                }
            } catch (InterruptedException e) {
                return;
            } catch (Exception e) {
                lastError = e.toString();
            }
        }
    }

    private static final String FIELDS = "status,message,country,countryCode,regionName,city,isp,org,as,lat,lon,query";

    private List<GeoInfo> queryBatch(List<String> ips) {
        List<GeoInfo> out = new ArrayList<>();
        try {
            StringBuilder body = new StringBuilder("[");
            for (int i = 0; i < ips.size(); i++) { if (i > 0) body.append(','); body.append('"').append(ips.get(i)).append('"'); }
            body.append(']');
            HttpRequest req = HttpRequest.newBuilder(URI.create("http://ip-api.com/batch?fields=" + FIELDS))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) { lastError = "HTTP " + resp.statusCode(); return out; }
            for (Map<String, String> o : MiniJson.parseObjects(resp.body())) {
                GeoInfo g = fromMap(o);
                if (g.ip != null) { geo.put(g.ip, g); out.add(g); }
            }
            lastError = "";
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        return out;
    }

    public static GeoInfo fromMap(Map<String, String> o) {
        GeoInfo g = new GeoInfo();
        g.ip = o.get("query");
        g.ok = "success".equals(o.get("status"));
        g.country = o.getOrDefault("country", "");
        g.countryCode = o.getOrDefault("countryCode", "");
        g.region = o.getOrDefault("regionName", "");
        g.city = o.getOrDefault("city", "");
        g.isp = o.getOrDefault("isp", "");
        g.org = o.getOrDefault("org", "");
        g.as = o.getOrDefault("as", "");
        try { g.lat = Double.parseDouble(o.get("lat")); g.lon = Double.parseDouble(o.get("lon")); } catch (Exception ignored) {}
        if (!g.ok) g.country = "(" + o.getOrDefault("message", "查無資料") + ")";
        return g;
    }

    // ---------- 快取 ----------
    private void loadCache() {
        if (!cacheFile.exists()) return;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(cacheFile), "UTF-8"))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] f = line.split("\t", -1);
                if (f.length < 11) continue;
                GeoInfo g = new GeoInfo();
                g.ip = f[0]; g.country = f[1]; g.countryCode = f[2]; g.region = f[3]; g.city = f[4];
                g.isp = f[5]; g.org = f[6]; g.as = f[7];
                try { g.lat = Double.parseDouble(f[8]); g.lon = Double.parseDouble(f[9]); } catch (Exception ignored) {}
                g.ok = true;
                if (!f[10].isEmpty()) hostnames.put(g.ip, f[10]);
                geo.put(g.ip, g);
            }
        } catch (Exception ignored) {}
    }

    public synchronized void saveCache() {
        try (PrintWriter pw = new PrintWriter(new OutputStreamWriter(new FileOutputStream(cacheFile), "UTF-8"))) {
            for (GeoInfo g : geo.values()) {
                if (!g.ok) continue;
                pw.println(String.join("\t", g.ip, clean(g.country), clean(g.countryCode), clean(g.region), clean(g.city),
                        clean(g.isp), clean(g.org), clean(g.as), String.valueOf(g.lat), String.valueOf(g.lon),
                        clean(hostnames.getOrDefault(g.ip, ""))));
            }
        } catch (Exception ignored) {}
    }

    private static String clean(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' '); }

    /** 極簡 JSON 解析：只處理「物件陣列」或「單一物件」且值為純量的情況（ip-api 的格式）。 */
    public static final class MiniJson {
        private static final Pattern OBJ = Pattern.compile("\\{[^{}]*\\}");
        private static final Pattern KV = Pattern.compile("\"(\\w+)\"\\s*:\\s*(\"((?:\\\\.|[^\"\\\\])*)\"|[-+0-9.eE]+|true|false|null)");

        public static List<Map<String, String>> parseObjects(String json) {
            List<Map<String, String>> list = new ArrayList<>();
            Matcher m = OBJ.matcher(json);
            while (m.find()) {
                Map<String, String> o = new HashMap<>();
                Matcher kv = KV.matcher(m.group());
                while (kv.find()) {
                    String v = kv.group(3) != null ? unescape(kv.group(3)) : kv.group(2);
                    o.put(kv.group(1), v);
                }
                list.add(o);
            }
            return list;
        }

        static String unescape(String s) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length()) {
                    char n = s.charAt(++i);
                    switch (n) {
                        case 'n': sb.append('\n'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (i + 4 < s.length()) { sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; }
                            break;
                        default: sb.append(n);
                    }
                } else sb.append(c);
            }
            return sb.toString();
        }
    }
}

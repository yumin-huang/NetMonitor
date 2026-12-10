package netmon;

import netmon.ConnectionScanner.Conn;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** 應用程式的核心：負責所有背景監測工作，介面只從這裡讀資料。 */
public final class AppContext {
    private static AppContext instance;
    public static synchronized AppContext get() { if (instance == null) instance = new AppContext(); return instance; }

    public final TrafficMonitor traffic = new TrafficMonitor();
    public final UsageStore usage = new UsageStore();
    public final ConnectionScanner scanner = new ConnectionScanner();
    public final PacketCapture capture = new PacketCapture();
    public final GeoService geo = GeoService.get();

    private final ScheduledExecutorService exec = Executors.newScheduledThreadPool(4, r -> {
        Thread t = new Thread(r, "monitor"); t.setDaemon(true); return t;
    });
    private final ScheduledExecutorService pingExec = Executors.newScheduledThreadPool(8, r -> {
        Thread t = new Thread(r, "ping"); t.setDaemon(true); return t;
    });

    // ---------- 流量 ----------
    public static final int HISTORY = 3600;
    public final RingBuffer totalRx = new RingBuffer(HISTORY), totalTx = new RingBuffer(HISTORY);
    public final Map<String, RingBuffer[]> ifaceHistory = new ConcurrentHashMap<>();
    /** 名稱 -> {下載速率, 上傳速率, 累計接收, 累計傳送, 計入總量} */
    public volatile Map<String, double[]> ifaceRates = new LinkedHashMap<>();
    public volatile double rateRx, rateTx, peakRx, peakTx;
    public volatile long sessionRx, sessionTx;
    public final long sessionStart = System.currentTimeMillis();
    private Map<String, long[]> prevCounters;
    private long prevTime;

    // ---------- 連線 ----------
    public volatile List<Conn> connections = new ArrayList<>();
    public final Map<String, HostRecord> hosts = new ConcurrentHashMap<>();
    private Set<String> prevConnKeys = new HashSet<>();
    private final Map<Integer, String> pidNames = new ConcurrentHashMap<>();
    private final File hostsFile = new File(Util.dataDir(), "hosts.tsv");

    // ---------- 品質 ----------
    public final List<PingTarget> targets = new CopyOnWriteArrayList<>();
    private final Map<PingTarget, ScheduledFuture<?>> pingTasks = new ConcurrentHashMap<>();
    private final Map<PingTarget, boolean[]> alarmState = new ConcurrentHashMap<>();

    // ---------- 事件 ----------
    public static final class Event {
        public final long time = System.currentTimeMillis();
        public final String level, source, message;
        Event(String level, String source, String message) { this.level = level; this.source = source; this.message = message; }
    }
    public final List<Event> events = new CopyOnWriteArrayList<>();
    private final List<Consumer<Event>> eventListeners = new CopyOnWriteArrayList<>();

    public volatile GeoService.GeoInfo publicInfo;
    private boolean started;

    private AppContext() {}

    public synchronized void start() {
        if (started) return;
        started = true;
        geo.setOnlineEnabled(Settings.geoOnline());
        loadHosts();
        exec.scheduleAtFixedRate(this::sampleTraffic, 0, 1, TimeUnit.SECONDS);
        exec.scheduleWithFixedDelay(this::scanConnections, 0, 2, TimeUnit.SECONDS);
        exec.scheduleAtFixedRate(() -> { usage.save(); saveHosts(); }, 30, 30, TimeUnit.SECONDS);
        exec.scheduleAtFixedRate(this::refreshPublicInfo, 0, 30, TimeUnit.MINUTES);
        exec.scheduleAtFixedRate(capture::refreshLocalIps, 30, 30, TimeUnit.SECONDS);
        for (String t : Settings.pingTargets()) addTarget(t);
        if (Settings.captureAuto()) exec.execute(capture::start);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> { usage.save(); saveHosts(); }));
    }

    // ================= 流量取樣 =================
    private void sampleTraffic() {
        try {
            long now = System.currentTimeMillis();
            Map<String, long[]> cur = traffic.read();
            if (cur.isEmpty()) return;
            double sec = prevTime == 0 ? 1 : Math.max(0.2, (now - prevTime) / 1000.0);
            Map<String, double[]> rates = new LinkedHashMap<>();
            long dRxTotal = 0, dTxTotal = 0;
            for (Map.Entry<String, long[]> e : cur.entrySet()) {
                long[] v = e.getValue();
                long[] p = prevCounters == null ? null : prevCounters.get(e.getKey());
                long drx = p == null ? 0 : Math.max(0, v[0] - p[0]);
                long dtx = p == null ? 0 : Math.max(0, v[1] - p[1]);
                // 計數器重置或異常跳動（> 100 Gbps）時忽略
                if (drx > 12_500_000_000L * sec) drx = 0;
                if (dtx > 12_500_000_000L * sec) dtx = 0;
                boolean counted = v.length > 2 && v[2] == 1;
                if (counted) { dRxTotal += drx; dTxTotal += dtx; }
                rates.put(e.getKey(), new double[]{drx / sec, dtx / sec, v[0], v[1], counted ? 1 : 0});
                RingBuffer[] h = ifaceHistory.computeIfAbsent(e.getKey(), k -> new RingBuffer[]{new RingBuffer(HISTORY), new RingBuffer(HISTORY)});
                if (p != null) { h[0].add(drx / sec); h[1].add(dtx / sec); }
            }
            if (prevCounters != null) {
                rateRx = dRxTotal / sec; rateTx = dTxTotal / sec;
                peakRx = Math.max(peakRx, rateRx); peakTx = Math.max(peakTx, rateTx);
                sessionRx += dRxTotal; sessionTx += dTxTotal;
                totalRx.add(rateRx); totalTx.add(rateTx);
                usage.add(dRxTotal, dTxTotal);
            }
            ifaceRates = rates;
            prevCounters = cur;
            prevTime = now;
            if (capture.isRunning()) capture.tick(sec);
        } catch (Throwable t) {
            // 背景工作不可因例外而停止
        }
    }

    // ================= 連線掃描 =================
    private void scanConnections() {
        try {
            List<Conn> list = scanner.scan();
            connections = list;
            capture.updatePortOwners(list);
            long now = System.currentTimeMillis();
            Set<String> keys = new HashSet<>();
            Set<String> activeIps = new HashSet<>();
            for (Conn c : list) {
                if (c.pid > 0 && !c.process.isEmpty()) pidNames.put(c.pid, c.process);
                if (!c.hasRemote() || isLoopback(c.remoteIp)) continue;
                keys.add(c.key());
                activeIps.add(c.remoteIp);
                HostRecord h = hosts.computeIfAbsent(c.remoteIp, HostRecord::new);
                synchronized (h) {
                    if (h.firstSeen == 0) h.firstSeen = now;
                    h.lastSeen = now;
                    if (!prevConnKeys.contains(c.key())) h.connCount++;
                    h.ports.add(c.remotePort);
                    if (!c.process.isEmpty()) h.processes.add(c.process);
                }
            }
            // 封包擷取可看到 UDP 的遠端（連線表看不到）
            if (capture.isRunning()) {
                for (PacketCapture.Endpoint e : capture.byEndpoint.values()) {
                    if (now - e.lastSeen > 3000 || isLoopback(e.ip) || e.ip.startsWith("ff") || e.ip.startsWith("224.")
                            || e.ip.startsWith("239.") || e.ip.equals("255.255.255.255")) continue;
                    String key = e.proto + "|cap|" + e.ip + ":" + e.port + "|" + e.localPort;
                    keys.add(key);
                    activeIps.add(e.ip);
                    HostRecord h = hosts.computeIfAbsent(e.ip, HostRecord::new);
                    synchronized (h) {
                        if (h.firstSeen == 0) h.firstSeen = now;
                        h.lastSeen = now;
                        if (!prevConnKeys.contains(key) && e.proto.equals("UDP")) h.connCount++;
                        if (e.port > 0) h.ports.add(e.port);
                        String pn = processName(e.pid);
                        if (!pn.isEmpty()) h.processes.add(pn);
                    }
                }
            }
            for (HostRecord h : hosts.values()) h.active = activeIps.contains(h.ip);
            prevConnKeys = keys;
        } catch (Throwable ignored) {}
    }

    private static boolean isLoopback(String ip) { return ip.startsWith("127.") || ip.equals("::1"); }

    public String processName(int pid) {
        if (pid < 0) return "";
        String n = pidNames.get(pid);
        if (n != null) return n;
        if (Util.isWindows()) n = netmon.win.WinNative.processName(pid);
        else if (Util.isLinux()) { List<String> l = Util.readLines("/proc/" + pid + "/comm"); n = l.isEmpty() ? "" : l.get(0).trim(); }
        if (n == null) n = "";
        if (!n.isEmpty()) pidNames.put(pid, n);
        return n;
    }

    private void loadHosts() {
        if (!hostsFile.exists()) return;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(hostsFile), "UTF-8"))) {
            String line;
            while ((line = br.readLine()) != null) {
                HostRecord h = HostRecord.parse(line);
                if (h != null) hosts.put(h.ip, h);
            }
        } catch (Exception ignored) {}
    }

    public synchronized void saveHosts() {
        try (PrintWriter pw = new PrintWriter(new OutputStreamWriter(new FileOutputStream(hostsFile), "UTF-8"))) {
            List<HostRecord> l = new ArrayList<>(hosts.values());
            l.sort((a, b) -> Long.compare(b.lastSeen, a.lastSeen));
            for (int i = 0; i < Math.min(l.size(), 50000); i++) pw.println(l.get(i).serialize());
        } catch (Exception ignored) {}
    }

    public void clearHosts() { hosts.clear(); saveHosts(); }

    // ================= 延遲監測 =================
    public static String resolveTarget(String host) {
        if (host.equals("閘道") || host.equalsIgnoreCase("gateway")) {
            String gw = NetInfo.defaultGateway();
            return gw == null ? "" : gw;
        }
        return host;
    }

    public PingTarget addTarget(String host) {
        for (PingTarget t : targets) if (t.host.equalsIgnoreCase(host)) return t;
        PingTarget t = new PingTarget(host, Settings.pingMethod(), Settings.statsWindow());
        targets.add(t);
        alarmState.put(t, new boolean[3]);
        int interval = Settings.pingIntervalMs();
        ScheduledFuture<?> f = pingExec.scheduleAtFixedRate(() -> {
            try {
                String h = resolveTarget(t.host);
                t.resolved = h;
                if (h.isEmpty()) return; // 找不到閘道等情況，不計入遺失
                double ms = Pinger.probe(h, t.method, Math.min(2000, Math.max(500, interval)));
                t.add(ms);
                checkAlarms(t);
            } catch (Throwable ignored) {}
        }, 0, interval, TimeUnit.MILLISECONDS);
        pingTasks.put(t, f);
        return t;
    }

    public void removeTarget(PingTarget t) {
        ScheduledFuture<?> f = pingTasks.remove(t);
        if (f != null) f.cancel(false);
        targets.remove(t);
        alarmState.remove(t);
    }

    public void saveTargets() {
        StringBuilder sb = new StringBuilder();
        for (PingTarget t : targets) { if (sb.length() > 0) sb.append(','); sb.append(t.host); }
        Settings.set("ping.targets", sb.toString());
    }

    private void checkAlarms(PingTarget t) {
        PingTarget.Stats s = t.stats();
        if (s.sent < 10) return;
        boolean[] a = alarmState.get(t);
        if (a == null) return;
        String name = t.host.equals("閘道") ? "閘道 (" + resolveTarget("閘道") + ")" : t.host;
        boolean loss = s.lossPct >= Settings.alertLoss();
        boolean lat = !Double.isNaN(s.avg) && s.avg >= Settings.alertLatency();
        boolean jit = !Double.isNaN(s.jitter) && s.jitter >= Settings.alertJitter();
        if (loss != a[0]) { a[0] = loss; fire(loss ? "警告" : "恢復", name, loss ? String.format("封包遺失率 %.1f%%（門檻 %.0f%%）", s.lossPct, Settings.alertLoss()) : "封包遺失恢復正常"); }
        if (lat != a[1]) { a[1] = lat; fire(lat ? "警告" : "恢復", name, lat ? "平均延遲 " + Util.formatMs(s.avg) + "（門檻 " + (int) Settings.alertLatency() + " ms）" : "延遲恢復正常"); }
        if (jit != a[2]) { a[2] = jit; fire(jit ? "警告" : "恢復", name, jit ? "抖動 " + Util.formatMs(s.jitter) + "（門檻 " + (int) Settings.alertJitter() + " ms）" : "抖動恢復正常"); }
    }

    public void fire(String level, String source, String msg) {
        Event e = new Event(level, source, msg);
        events.add(e);
        while (events.size() > 2000) events.remove(0);
        for (Consumer<Event> l : eventListeners) { try { l.accept(e); } catch (Exception ignored) {} }
    }

    public void addEventListener(Consumer<Event> l) { eventListeners.add(l); }

    private void refreshPublicInfo() {
        if (!Settings.geoOnline()) return;
        GeoService.GeoInfo g = NetInfo.publicInfo();
        if (g != null) publicInfo = g;
    }

    public void refreshPublicInfoAsync() { exec.execute(this::refreshPublicInfo); }
    public void runAsync(Runnable r) { exec.execute(r); }
}

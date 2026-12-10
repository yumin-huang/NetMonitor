package netmon;

import com.sun.jna.*;
import com.sun.jna.ptr.PointerByReference;

import java.io.File;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;

/**
 * 透過 Npcap（Windows）或 libpcap（Linux/macOS）擷取封包標頭，統計「每個程式」與「每個遠端主機」的流量。
 * 只讀取封包標頭（前 128 bytes），不讀取內容。需要安裝 Npcap；Linux/macOS 需要 root 權限。
 */
public class PacketCapture {

    interface Pcap extends Library {
        int pcap_findalldevs(PointerByReference alldevs, byte[] errbuf);
        void pcap_freealldevs(Pointer alldevs);
        Pointer pcap_open_live(String dev, int snaplen, int promisc, int toMs, byte[] errbuf);
        int pcap_next_ex(Pointer p, PointerByReference hdr, PointerByReference data);
        int pcap_datalink(Pointer p);
        void pcap_close(Pointer p);
        void pcap_breakloop(Pointer p);
        String pcap_lib_version();
    }

    /** 收發計數器，每秒呼叫 tick() 計算速率。 */
    public static class Counter {
        public final LongAdder rx = new LongAdder(), tx = new LongAdder(), rxPk = new LongAdder(), txPk = new LongAdder();
        public volatile long lastSeen = System.currentTimeMillis(), firstSeen = System.currentTimeMillis();
        public volatile long rateRx, rateTx, ratePk;
        private long lastRx, lastTx, lastPk;

        void add(boolean upload, int len) {
            if (upload) { tx.add(len); txPk.increment(); } else { rx.add(len); rxPk.increment(); }
            lastSeen = System.currentTimeMillis();
        }

        public void tick(double seconds) {
            long r = rx.sum(), t = tx.sum(), p = rxPk.sum() + txPk.sum();
            rateRx = (long) ((r - lastRx) / seconds); rateTx = (long) ((t - lastTx) / seconds); ratePk = (long) ((p - lastPk) / seconds);
            lastRx = r; lastTx = t; lastPk = p;
        }
        public long totalPk() { return rxPk.sum() + txPk.sum(); }
    }

    /** 某程式與某遠端端點之間的流量。 */
    public static class Endpoint extends Counter {
        public final int pid; public final String proto, ip; public final int port; public final int localPort;
        Endpoint(int pid, String proto, String ip, int port, int localPort) {
            this.pid = pid; this.proto = proto; this.ip = ip; this.port = port; this.localPort = localPort;
        }
    }

    public enum State { STOPPED, RUNNING, NOT_INSTALLED, NO_PERMISSION, ERROR }

    private Pcap pcap;
    private volatile State state = State.STOPPED;
    private volatile String message = "尚未啟動";
    private final List<Pointer> handles = new CopyOnWriteArrayList<>();
    private final List<Thread> threads = new CopyOnWriteArrayList<>();
    private volatile boolean running;

    public final Map<Integer, Counter> byPid = new ConcurrentHashMap<>();
    public final Map<String, Counter> byRemote = new ConcurrentHashMap<>();
    public final Map<String, Endpoint> byEndpoint = new ConcurrentHashMap<>();
    public final Counter total = new Counter();
    public final LongAdder packets = new LongAdder();

    /** "T:port" / "U:port" -> pid，由連線掃描定期更新 */
    private volatile Map<String, Integer> portOwner = new HashMap<>();
    private volatile Set<String> localIps = new HashSet<>();
    private final List<String> openedDevices = new CopyOnWriteArrayList<>();

    public State state() { return state; }
    public String message() { return message; }
    public List<String> openedDevices() { return openedDevices; }
    public boolean isRunning() { return state == State.RUNNING; }

    public void updatePortOwners(List<ConnectionScanner.Conn> conns) {
        Map<String, Integer> m = new HashMap<>();
        for (ConnectionScanner.Conn c : conns) {
            if (c.pid <= 0) continue;
            m.put((c.proto.equals("TCP") ? "T:" : "U:") + c.localPort, c.pid);
        }
        portOwner = m;
    }

    /** 測試用 */
    void setLocalIps(Set<String> ips) { localIps = ips; }

    public void refreshLocalIps() {
        Set<String> s = new HashSet<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (InetAddress a : Collections.list(ni.getInetAddresses())) s.add(Util.normalizeIp(a.getHostAddress()));
            }
        } catch (Exception ignored) {}
        if (!s.isEmpty()) localIps = s;
    }

    private boolean loadLibrary() {
        if (pcap != null) return true;
        try {
            if (Platform.isWindows()) {
                String sys = System.getenv().getOrDefault("SystemRoot", "C:\\Windows");
                File npcap = new File(sys, "System32\\Npcap");
                if (npcap.isDirectory()) {
                    netmon.win.WinNative.setDllDirectory(npcap.getAbsolutePath());
                    NativeLibrary.addSearchPath("wpcap", npcap.getAbsolutePath());
                }
                pcap = Native.load("wpcap", Pcap.class);
            } else {
                pcap = Native.load("pcap", Pcap.class);
            }
            return true;
        } catch (Throwable t) {
            state = State.NOT_INSTALLED;
            message = Platform.isWindows()
                    ? "找不到 Npcap。請到 https://npcap.com 下載安裝（安裝時勾選「WinPcap API-compatible Mode」可提高相容性）。"
                    : "找不到 libpcap。";
            return false;
        }
    }

    public synchronized void start() {
        if (running) return;
        refreshLocalIps();
        if (!loadLibrary()) return;
        PointerByReference all = new PointerByReference();
        byte[] err = new byte[512];
        if (pcap.pcap_findalldevs(all, err) != 0 || all.getValue() == null) {
            state = State.NO_PERMISSION;
            message = "無法列出網路介面：" + Native.toString(err)
                    + (Platform.isWindows() ? "（Npcap 安裝時若勾選「限制僅系統管理員可用」，請以系統管理員身分執行）" : "（請以 root / sudo 執行）");
            return;
        }
        int ps = Native.POINTER_SIZE;
        List<String[]> devs = new ArrayList<>();
        Set<String> ips = new HashSet<>(localIps);
        for (Pointer p = all.getValue(); p != null; p = p.getPointer(0)) {
            String name = p.getPointer(ps) != null ? p.getPointer(ps).getString(0) : null;
            String desc = p.getPointer(2L * ps) != null ? p.getPointer(2L * ps).getString(0) : "";
            int flags = p.getInt(4L * ps);
            boolean loop = (flags & 1) != 0;
            boolean hasAddr = false;
            for (Pointer a = p.getPointer(3L * ps); a != null; a = a.getPointer(0)) {
                Pointer sa = a.getPointer(ps);
                if (sa == null) continue;
                String ip = sockaddrToIp(sa);
                if (ip != null) { hasAddr = true; ips.add(ip); }
            }
            if (name != null && hasAddr && !loop && !name.equals("any")) devs.add(new String[]{name, desc});
        }
        pcap.pcap_freealldevs(all.getValue());
        localIps = ips;
        if (devs.isEmpty()) { state = State.ERROR; message = "沒有可擷取的網路介面"; return; }

        running = true;
        openedDevices.clear();
        StringBuilder errors = new StringBuilder();
        for (String[] d : devs) {
            Pointer h = pcap.pcap_open_live(d[0], 128, 0, 200, err);
            if (h == null) { errors.append(d[1].isEmpty() ? d[0] : d[1]).append(": ").append(Native.toString(err)).append("\n"); continue; }
            handles.add(h);
            openedDevices.add(d[1].isEmpty() ? d[0] : d[1]);
            int link = pcap.pcap_datalink(h);
            Thread t = new Thread(() -> loop(h, link), "pcap-" + d[0]);
            t.setDaemon(true);
            t.start();
            threads.add(t);
        }
        if (handles.isEmpty()) {
            running = false;
            state = State.NO_PERMISSION;
            message = "無法開啟任何介面（權限不足？）\n" + errors;
        } else {
            state = State.RUNNING;
            String ver = "";
            try { ver = pcap.pcap_lib_version(); } catch (Throwable ignored) {}
            message = "擷取中（" + handles.size() + " 個介面）" + (ver.isEmpty() ? "" : " — " + ver);
        }
    }

    public synchronized void stop() {
        running = false;
        for (Pointer h : handles) { try { pcap.pcap_breakloop(h); } catch (Throwable ignored) {} }
        for (Thread t : threads) { try { t.join(1000); } catch (InterruptedException ignored) {} }
        threads.clear();
        handles.clear();
        if (state == State.RUNNING) { state = State.STOPPED; message = "已停止"; }
    }

    private String sockaddrToIp(Pointer sa) {
        try {
            int fam = Platform.isMac() ? (sa.getByte(1) & 0xff) : (sa.getShort(0) & 0xffff);
            if (fam == 2) { byte[] b = sa.getByteArray(4, 4); return InetAddress.getByAddress(b).getHostAddress(); }
            boolean v6 = (Platform.isWindows() && fam == 23) || (Platform.isLinux() && fam == 10) || (Platform.isMac() && fam == 30);
            if (v6) { byte[] b = sa.getByteArray(8, 16); return Util.normalizeIp(InetAddress.getByAddress(b).getHostAddress()); }
        } catch (Exception ignored) {}
        return null;
    }

    private void loop(Pointer h, int link) {
        PointerByReference hdr = new PointerByReference(), data = new PointerByReference();
        int capOff = Platform.isWindows() ? 8 : Native.LONG_SIZE * 2;
        try {
            while (running) {
                int r = pcap.pcap_next_ex(h, hdr, data);
                if (r == 1) {
                    Pointer hp = hdr.getValue();
                    int caplen = hp.getInt(capOff), len = hp.getInt(capOff + 4);
                    byte[] pkt = data.getValue().getByteArray(0, Math.min(caplen, 128));
                    try { handle(pkt, len, link); } catch (RuntimeException ignored) {}
                } else if (r < 0) break;
            }
        } finally {
            try { pcap.pcap_close(h); } catch (Throwable ignored) {}
        }
    }

    // ---------------- 封包解析 ----------------
    void handle(byte[] p, int wireLen, int link) {
        int off;
        switch (link) {
            case 1: { // Ethernet
                if (p.length < 14) return;
                int et = u16(p, 12); off = 14;
                while ((et == 0x8100 || et == 0x88a8) && p.length >= off + 4) { et = u16(p, off + 2); off += 4; }
                if (et != 0x0800 && et != 0x86dd) return;
                break;
            }
            case 0: case 108: off = 4; break;          // BSD loopback / NULL
            case 113: off = 16; break;                 // Linux cooked
            case 276: off = 20; break;                 // Linux cooked v2
            case 12: case 14: case 101: off = 0; break; // Raw IP
            default: return;
        }
        if (p.length < off + 20) return;
        int ver = (p[off] >> 4) & 0xf;
        String src, dst; int proto, l4;
        if (ver == 4) {
            int ihl = (p[off] & 0xf) * 4;
            proto = p[off + 9] & 0xff;
            src = ip4(p, off + 12); dst = ip4(p, off + 16);
            l4 = off + ihl;
        } else if (ver == 6) {
            if (p.length < off + 40) return;
            proto = p[off + 6] & 0xff;
            src = ip6(p, off + 8); dst = ip6(p, off + 24);
            l4 = off + 40;
        } else return;
        int sp = 0, dp = 0;
        if ((proto == 6 || proto == 17) && p.length >= l4 + 4) { sp = u16(p, l4); dp = u16(p, l4 + 2); }

        Set<String> local = localIps;
        boolean upload;
        if (local.contains(src)) upload = true;
        else if (local.contains(dst)) upload = false;
        else return; // 非本機流量（廣播、多播等）

        String remote = upload ? dst : src;
        int lport = upload ? sp : dp, rport = upload ? dp : sp;
        String pn = proto == 6 ? "TCP" : proto == 17 ? "UDP" : proto == 1 || proto == 58 ? "ICMP" : "IP" + proto;
        Integer pid = proto == 6 || proto == 17 ? portOwner.get((proto == 6 ? "T:" : "U:") + lport) : null;
        int ipid = pid == null ? -1 : pid;

        packets.increment();
        total.add(upload, wireLen);
        byPid.computeIfAbsent(ipid, k -> new Counter()).add(upload, wireLen);
        byRemote.computeIfAbsent(remote, k -> new Counter()).add(upload, wireLen);
        String key = ipid + "|" + pn + "|" + remote + "|" + rport;
        byEndpoint.computeIfAbsent(key, k -> new Endpoint(ipid, pn, remote, rport, lport)).add(upload, wireLen);
    }

    /** 每秒呼叫：更新速率並清除 15 分鐘沒有活動的端點。 */
    public void tick(double seconds) {
        total.tick(seconds);
        long now = System.currentTimeMillis();
        for (Counter c : byPid.values()) c.tick(seconds);
        for (Counter c : byRemote.values()) c.tick(seconds);
        byEndpoint.values().removeIf(e -> now - e.lastSeen > 15 * 60_000);
        for (Counter c : byEndpoint.values()) c.tick(seconds);
    }

    public void reset() { byPid.clear(); byRemote.clear(); byEndpoint.clear(); }

    private static int u16(byte[] p, int o) { return ((p[o] & 0xff) << 8) | (p[o + 1] & 0xff); }

    private static String ip4(byte[] p, int o) {
        return (p[o] & 0xff) + "." + (p[o + 1] & 0xff) + "." + (p[o + 2] & 0xff) + "." + (p[o + 3] & 0xff);
    }

    private static String ip6(byte[] p, int o) {
        try {
            return Util.normalizeIp(InetAddress.getByAddress(Arrays.copyOfRange(p, o, o + 16)).getHostAddress());
        } catch (Exception e) { return "::"; }
    }
}

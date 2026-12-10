package netmon.win;

import com.sun.jna.*;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;
import netmon.ConnectionScanner.Conn;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Windows 原生 API（iphlpapi.dll / kernel32.dll）。
 * 比呼叫 netstat / ping.exe 更快、更精準；任何失敗時呼叫端會自動改用指令模式。
 */
public final class WinNative {
    private WinNative() {}

    interface IpHlp extends StdCallLibrary {
        int GetExtendedTcpTable(Pointer table, IntByReference size, boolean order, int af, int tableClass, int reserved);
        int GetExtendedUdpTable(Pointer table, IntByReference size, boolean order, int af, int tableClass, int reserved);
        int GetIfTable2(PointerByReference table);
        void FreeMibTable(Pointer p);
        Pointer IcmpCreateFile();
        boolean IcmpCloseHandle(Pointer h);
        int IcmpSendEcho(Pointer h, int dest, Pointer data, short size, Pointer options, Pointer reply, int replySize, int timeout);
    }

    interface Kernel32 extends StdCallLibrary {
        Pointer OpenProcess(int access, boolean inherit, int pid);
        boolean CloseHandle(Pointer h);
        boolean QueryFullProcessImageNameW(Pointer h, int flags, char[] buf, IntByReference size);
        boolean SetDllDirectoryW(WString path);
        int GetLastError();
    }

    private static IpHlp ip;
    private static Kernel32 k32;
    private static final boolean AVAILABLE;

    static {
        boolean ok = false;
        if (Platform.isWindows()) {
            try {
                ip = Native.load("iphlpapi", IpHlp.class, W32APIOptions.DEFAULT_OPTIONS);
                k32 = Native.load("kernel32", Kernel32.class, W32APIOptions.DEFAULT_OPTIONS);
                ok = true;
            } catch (Throwable t) {
                ok = false;
            }
        }
        AVAILABLE = ok;
    }

    public static boolean available() { return AVAILABLE; }

    static Kernel32 kernel32() { return k32; }

    // ================= 連線表 =================
    private static final int AF_INET = 2, AF_INET6 = 23;
    private static final int TCP_TABLE_OWNER_PID_ALL = 5, UDP_TABLE_OWNER_PID = 1;
    private static final String[] TCP_STATES = {"", "CLOSED", "LISTEN", "SYN_SENT", "SYN_RCVD", "ESTABLISHED",
            "FIN_WAIT1", "FIN_WAIT2", "CLOSE_WAIT", "CLOSING", "LAST_ACK", "TIME_WAIT", "DELETE_TCB"};

    private static Memory fetchTable(boolean tcp, int af) {
        IntByReference size = new IntByReference(0);
        int cls = tcp ? TCP_TABLE_OWNER_PID_ALL : UDP_TABLE_OWNER_PID;
        for (int attempt = 0; attempt < 5; attempt++) {
            int need = Math.max(size.getValue(), 4096);
            Memory m = new Memory(need + 4096);
            size.setValue((int) m.size());
            int r = tcp ? ip.GetExtendedTcpTable(m, size, false, af, cls, 0)
                        : ip.GetExtendedUdpTable(m, size, false, af, cls, 0);
            if (r == 0) return m;
            if (r != 122) return null; // ERROR_INSUFFICIENT_BUFFER 以外的錯誤
        }
        return null;
    }

    private static int port(int raw) { return ((raw & 0xff) << 8) | ((raw >> 8) & 0xff); }

    private static String ipv4(Pointer p, long off) {
        byte[] b = p.getByteArray(off, 4);
        return (b[0] & 0xff) + "." + (b[1] & 0xff) + "." + (b[2] & 0xff) + "." + (b[3] & 0xff);
    }

    private static String ipv6(Pointer p, long off) {
        try { return InetAddress.getByAddress(p.getByteArray(off, 16)).getHostAddress(); }
        catch (Exception e) { return "::"; }
    }

    /** 以原生 API 讀取所有 TCP/UDP 連線（含 PID）。失敗回傳 null。 */
    public static List<Conn> connections() {
        if (!AVAILABLE) return null;
        try {
            List<Conn> list = new ArrayList<>();
            Memory m = fetchTable(true, AF_INET);
            if (m == null) return null;
            int n = m.getInt(0);
            for (int i = 0; i < n; i++) {
                long o = 4 + i * 24L;
                int st = m.getInt(o);
                int pid = m.getInt(o + 20);
                list.add(new Conn("TCP", ipv4(m, o + 4), port(m.getInt(o + 8)), ipv4(m, o + 12),
                        st == 2 ? 0 : port(m.getInt(o + 16)), st < TCP_STATES.length ? TCP_STATES[st] : "?", pid, processName(pid)));
            }
            m = fetchTable(true, AF_INET6);
            if (m != null) {
                n = m.getInt(0);
                for (int i = 0; i < n; i++) {
                    long o = 4 + i * 56L;
                    int st = m.getInt(o + 48);
                    int pid = m.getInt(o + 52);
                    list.add(new Conn("TCP", ipv6(m, o), port(m.getInt(o + 20)), ipv6(m, o + 24),
                            st == 2 ? 0 : port(m.getInt(o + 44)), st < TCP_STATES.length ? TCP_STATES[st] : "?", pid, processName(pid)));
                }
            }
            m = fetchTable(false, AF_INET);
            if (m != null) {
                n = m.getInt(0);
                for (int i = 0; i < n; i++) {
                    long o = 4 + i * 12L;
                    int pid = m.getInt(o + 8);
                    list.add(new Conn("UDP", ipv4(m, o), port(m.getInt(o + 4)), "*", 0, "", pid, processName(pid)));
                }
            }
            m = fetchTable(false, AF_INET6);
            if (m != null) {
                n = m.getInt(0);
                for (int i = 0; i < n; i++) {
                    long o = 4 + i * 28L;
                    int pid = m.getInt(o + 24);
                    list.add(new Conn("UDP", ipv6(m, o), port(m.getInt(o + 20)), "*", 0, "", pid, processName(pid)));
                }
            }
            return list;
        } catch (Throwable t) {
            return null;
        }
    }

    // ================= 程式名稱 =================
    private static final Map<Integer, String[]> procCache = new ConcurrentHashMap<>();
    private static long procCacheTime = 0;

    /** 回傳程式檔名（例如 chrome.exe）。 */
    public static String processName(int pid) {
        String[] r = processInfo(pid);
        return r == null ? "" : r[0];
    }

    /** 回傳完整路徑。 */
    public static String processPath(int pid) {
        String[] r = processInfo(pid);
        return r == null ? "" : r[1];
    }

    private static String[] processInfo(int pid) {
        if (pid == 0) return new String[]{"System Idle", ""};
        if (pid == 4) return new String[]{"System", ""};
        if (!AVAILABLE || pid < 0) return null;
        if (System.currentTimeMillis() - procCacheTime > 60000) { procCache.clear(); procCacheTime = System.currentTimeMillis(); }
        return procCache.computeIfAbsent(pid, p -> {
            Pointer h = null;
            try {
                h = k32.OpenProcess(0x1000 /* PROCESS_QUERY_LIMITED_INFORMATION */, false, p);
                if (h == null) return new String[]{"", ""};
                char[] buf = new char[1024];
                IntByReference sz = new IntByReference(buf.length);
                if (k32.QueryFullProcessImageNameW(h, 0, buf, sz)) {
                    String path = new String(buf, 0, sz.getValue());
                    int s = path.lastIndexOf('\\');
                    return new String[]{s >= 0 ? path.substring(s + 1) : path, path};
                }
                return new String[]{"", ""};
            } catch (Throwable t) {
                return new String[]{"", ""};
            } finally {
                if (h != null) k32.CloseHandle(h);
            }
        });
    }

    // ================= 網卡計數器 (GetIfTable2) =================
    public static final class IfStat {
        public String alias, description;
        public int index, type, operStatus;
        public long rx, tx, rxErrors, txErrors, rxDiscards, txDiscards, speedRx, speedTx, mtu;
        public boolean hardware;
        public String mac = "";

        public boolean isWifi() { return type == 71; }
        public boolean isEthernet() { return type == 6; }
        public String typeName() {
            switch (type) {
                case 6: return "有線網路";
                case 71: return "Wi-Fi";
                case 24: return "迴路";
                case 23: return "PPP";
                case 131: return "通道 (Tunnel)";
                case 243: case 244: return "行動網路";
                default: return "其他 (" + type + ")";
            }
        }
    }

    private static final int ROW_SIZE = 1352;

    /** 讀取所有實體/啟用中網卡的計數器。失敗回傳 null。 */
    public static List<IfStat> interfaces() {
        if (!AVAILABLE) return null;
        PointerByReference ref = new PointerByReference();
        try {
            if (ip.GetIfTable2(ref) != 0) return null;
            Pointer t = ref.getValue();
            int n = t.getInt(0);
            List<IfStat> list = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                long o = 8 + (long) i * ROW_SIZE;
                byte flags = t.getByte(o + 1152);
                boolean filter = (flags & 0x02) != 0;
                if (filter) continue;
                IfStat s = new IfStat();
                s.index = t.getInt(o + 8);
                s.alias = t.getWideString(o + 28);
                s.description = t.getWideString(o + 542);
                int macLen = Math.min(32, t.getInt(o + 1056));
                byte[] mac = t.getByteArray(o + 1060, macLen);
                StringBuilder sb = new StringBuilder();
                for (byte b : mac) { if (sb.length() > 0) sb.append('-'); sb.append(String.format("%02X", b)); }
                s.mac = sb.toString();
                s.mtu = t.getInt(o + 1124) & 0xffffffffL;
                s.type = t.getInt(o + 1128);
                s.hardware = (flags & 0x01) != 0;
                s.operStatus = t.getInt(o + 1156);
                s.speedTx = t.getLong(o + 1192);
                s.speedRx = t.getLong(o + 1200);
                s.rx = t.getLong(o + 1208);
                s.rxDiscards = t.getLong(o + 1232);
                s.rxErrors = t.getLong(o + 1240);
                s.tx = t.getLong(o + 1280);
                s.txDiscards = t.getLong(o + 1304);
                s.txErrors = t.getLong(o + 1312);
                list.add(s);
            }
            return list;
        } catch (Throwable e) {
            return null;
        } finally {
            if (ref.getValue() != null) { try { ip.FreeMibTable(ref.getValue()); } catch (Throwable ignored) {} }
        }
    }

    // ================= ICMP (IcmpSendEcho) =================
    public static final int IP_SUCCESS = 0, IP_TTL_EXPIRED_TRANSIT = 11013, IP_REQ_TIMED_OUT = 11010;

    public static final class EchoResult {
        public final int status; public final double rtt; public final String from;
        EchoResult(int s, double r, String f) { status = s; rtt = r; from = f; }
        public boolean reached() { return status == IP_SUCCESS; }
        public boolean ttlExpired() { return status == IP_TTL_EXPIRED_TRANSIT || status == 11014; }
        public boolean gotReply() { return reached() || ttlExpired(); }
    }

    private static final ThreadLocal<Pointer> ICMP_HANDLE = new ThreadLocal<>();
    private static final Memory PAYLOAD = new Memory(32);
    static {
        for (int i = 0; i < 32; i++) PAYLOAD.setByte(i, (byte) ('a' + (i % 23)));
    }

    /** 送出一個 ICMP Echo（僅 IPv4）。ttl<=0 表示預設。不可用時回傳 null。 */
    public static EchoResult icmpEcho(InetAddress addr, int ttl, int timeoutMs) {
        if (!AVAILABLE || !(addr instanceof Inet4Address)) return null;
        try {
            Pointer h = ICMP_HANDLE.get();
            if (h == null) {
                h = ip.IcmpCreateFile();
                if (h == null || Pointer.nativeValue(h) == -1) return null;
                ICMP_HANDLE.set(h);
            }
            byte[] b = addr.getAddress();
            int dest = (b[0] & 0xff) | ((b[1] & 0xff) << 8) | ((b[2] & 0xff) << 16) | ((b[3] & 0xff) << 24);
            int ps = Native.POINTER_SIZE;
            Memory opt = null;
            if (ttl > 0) {
                opt = new Memory(ps * 2L);
                opt.clear();
                opt.setByte(0, (byte) ttl);
            }
            Memory reply = new Memory(512);
            reply.clear();
            long t0 = System.nanoTime();
            int n = ip.IcmpSendEcho(h, dest, PAYLOAD, (short) 32, opt, reply, (int) reply.size(), timeoutMs);
            double wall = (System.nanoTime() - t0) / 1e6;
            int status = reply.getInt(4);
            String from = ipv4(reply, 0);
            if (n == 0 && from.equals("0.0.0.0")) return new EchoResult(IP_REQ_TIMED_OUT, Double.NaN, "");
            int rtt = reply.getInt(8);
            // RoundTripTime 解析度為 1ms；<1ms 時以實際經過時間估計
            double r = rtt > 0 ? rtt : Math.min(wall, 1.0);
            return new EchoResult(status, r, from);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 設定 DLL 搜尋目錄（載入 Npcap 用）。 */
    public static void setDllDirectory(String dir) {
        if (AVAILABLE) { try { k32.SetDllDirectoryW(new WString(dir)); } catch (Throwable ignored) {} }
    }
}

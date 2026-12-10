package netmon;

import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/** 列出目前所有 TCP/UDP 連線及其所屬程式。 */
public class ConnectionScanner {

    public static final class Conn {
        public final String proto, localIp, remoteIp, state;
        public final int localPort, remotePort, pid;
        public final String process;

        public Conn(String proto, String localIp, int localPort, String remoteIp, int remotePort,
                    String state, int pid, String process) {
            this.proto = proto; this.localIp = Util.normalizeIp(localIp); this.localPort = localPort;
            this.remoteIp = Util.normalizeIp(remoteIp); this.remotePort = remotePort;
            this.state = state == null ? "" : state; this.pid = pid; this.process = process == null ? "" : process;
        }

        public String key() { return proto + "|" + localIp + ":" + localPort + "|" + remoteIp + ":" + remotePort; }

        public boolean hasRemote() {
            return remotePort > 0 && !remoteIp.isEmpty() && !remoteIp.equals("*")
                    && !remoteIp.equals("0.0.0.0") && !remoteIp.equals("::");
        }

        public static String addr(String ip, int port) {
            if (ip.isEmpty() || ip.equals("*")) return "*";
            String p = port <= 0 ? "*" : String.valueOf(port);
            return ip.contains(":") ? "[" + ip + "]:" + p : ip + ":" + p;
        }
    }

    private Map<Integer, String> winProcNames = new HashMap<>();
    private long winProcTime = 0;

    public List<Conn> scan() {
        try {
            switch (Util.OS_TYPE) {
                case WINDOWS: return scanWindows();
                case MAC: return scanMac();
                default: return scanLinux();
            }
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    // ================= Linux =================
    private static final String[] TCP_STATES = {"", "ESTABLISHED", "SYN_SENT", "SYN_RECV", "FIN_WAIT1",
            "FIN_WAIT2", "TIME_WAIT", "CLOSE", "CLOSE_WAIT", "LAST_ACK", "LISTEN", "CLOSING", "NEW_SYN_RECV"};

    private List<Conn> scanLinux() {
        Map<Long, int[]> inodeToPid = new HashMap<>();
        Map<Integer, String> pidName = new HashMap<>();
        mapLinuxInodes(inodeToPid, pidName);
        List<Conn> list = new ArrayList<>();
        for (String proto : new String[]{"tcp", "tcp6", "udp", "udp6"}) {
            List<String> lines = Util.readLines("/proc/net/" + proto);
            for (int i = 1; i < lines.size(); i++) {
                String[] f = lines.get(i).trim().split("\\s+");
                if (f.length < 10) continue;
                try {
                    String[] l = f[1].split(":"), r = f[2].split(":");
                    int st = Integer.parseInt(f[3], 16);
                    String state = proto.startsWith("tcp") ? (st < TCP_STATES.length ? TCP_STATES[st] : "?") : (st == 7 ? "" : "ESTABLISHED");
                    long inode = Long.parseLong(f[9]);
                    int[] pid = inodeToPid.get(inode);
                    int p = pid == null ? -1 : pid[0];
                    list.add(new Conn(proto.startsWith("tcp") ? "TCP" : "UDP",
                            hexToIp(l[0]), Integer.parseInt(l[1], 16), hexToIp(r[0]), Integer.parseInt(r[1], 16),
                            state, p, pidName.getOrDefault(p, "")));
                } catch (Exception ignored) {}
            }
        }
        return list;
    }

    private void mapLinuxInodes(Map<Long, int[]> inodeToPid, Map<Integer, String> pidName) {
        File[] procs = new File("/proc").listFiles((d, n) -> n.chars().allMatch(Character::isDigit));
        if (procs == null) return;
        for (File pd : procs) {
            File[] fds = new File(pd, "fd").listFiles();
            if (fds == null) continue;
            int pid = Integer.parseInt(pd.getName());
            boolean any = false;
            for (File fd : fds) {
                try {
                    String link = Files.readSymbolicLink(fd.toPath()).toString();
                    if (link.startsWith("socket:[")) {
                        inodeToPid.put(Long.parseLong(link.substring(8, link.length() - 1)), new int[]{pid});
                        any = true;
                    }
                } catch (Exception ignored) {}
            }
            if (any) {
                List<String> c = Util.readLines(pd + "/comm");
                pidName.put(pid, c.isEmpty() ? "" : c.get(0).trim());
            }
        }
    }

    static String hexToIp(String hex) {
        if (hex.length() == 8) {
            long v = Long.parseLong(hex, 16);
            return (v & 0xff) + "." + ((v >> 8) & 0xff) + "." + ((v >> 16) & 0xff) + "." + ((v >> 24) & 0xff);
        }
        // IPv6：4 個 32 位元字組，各自為 little-endian
        byte[] b = new byte[16];
        for (int w = 0; w < 4; w++) {
            for (int i = 0; i < 4; i++) {
                int idx = w * 8 + (3 - i) * 2;
                b[w * 4 + i] = (byte) Integer.parseInt(hex.substring(idx, idx + 2), 16);
            }
        }
        try {
            return java.net.InetAddress.getByAddress(b).getHostAddress();
        } catch (Exception e) {
            return hex;
        }
    }

    // ================= Windows =================
    private List<Conn> scanWindows() {
        List<Conn> nat = netmon.win.WinNative.connections();
        if (nat != null) return nat;
        refreshWinProcNames();
        return parseWindowsNetstat(Util.run(8000, "netstat", "-ano"), winProcNames);
    }

    /** 解析 Windows「netstat -ano」輸出。 */
    public static List<Conn> parseWindowsNetstat(List<String> lines, Map<Integer, String> names) {
        List<Conn> list = new ArrayList<>();
        for (String line : lines) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 4) continue;
            String proto = f[0].toUpperCase(Locale.ROOT);
            if (!proto.equals("TCP") && !proto.equals("UDP")) continue;
            try {
                String[] la = splitHostPort(f[1]), ra = splitHostPort(f[2]);
                String state = ""; int pid;
                if (proto.equals("TCP") && f.length >= 5) { state = f[3]; pid = Integer.parseInt(f[4]); }
                else pid = Integer.parseInt(f[f.length - 1]);
                list.add(new Conn(proto, la[0], parsePort(la[1]), ra[0], parsePort(ra[1]), state, pid,
                        names.getOrDefault(pid, "")));
            } catch (Exception ignored) {}
        }
        return list;
    }

    private void refreshWinProcNames() {
        if (System.currentTimeMillis() - winProcTime < 10000) return;
        winProcNames = parseTasklist(Util.run(8000, "tasklist", "/fo", "csv", "/nh"));
        winProcTime = System.currentTimeMillis();
    }

    /** 解析「tasklist /fo csv /nh」輸出。 */
    public static Map<Integer, String> parseTasklist(List<String> lines) {
        Map<Integer, String> m = new HashMap<>();
        Pattern p = Pattern.compile("^\"([^\"]*)\",\"(\\d+)\"");
        for (String line : lines) {
            Matcher mt = p.matcher(line.trim());
            if (mt.find()) m.put(Integer.parseInt(mt.group(2)), mt.group(1));
        }
        return m;
    }

    // ================= macOS =================
    private List<Conn> scanMac() {
        List<Conn> list = new ArrayList<>();
        List<String> out = Util.run(8000, "lsof", "-nP", "-iTCP", "-iUDP", "-F", "pcPnT");
        int pid = -1; String cmd = "", proto = "", name = null, state = "";
        for (String line : out) {
            if (line.isEmpty()) continue;
            char t = line.charAt(0);
            String v = line.substring(1);
            switch (t) {
                case 'p': flushMac(list, proto, name, state, pid, cmd); name = null; pid = parsePort(v); break;
                case 'c': cmd = v; break;
                case 'f': flushMac(list, proto, name, state, pid, cmd); name = null; state = ""; proto = ""; break;
                case 'P': proto = v; break;
                case 'n': name = v; break;
                case 'T': if (v.startsWith("ST=")) state = v.substring(3); break;
                default: break;
            }
        }
        flushMac(list, proto, name, state, pid, cmd);
        if (list.isEmpty()) list = scanMacNetstat();
        return list;
    }

    private void flushMac(List<Conn> list, String proto, String name, String state, int pid, String cmd) {
        if (name == null || proto.isEmpty()) return;
        String local = name, remote = "*:*";
        int arrow = name.indexOf("->");
        if (arrow >= 0) { local = name.substring(0, arrow); remote = name.substring(arrow + 2); }
        String[] la = splitHostPort(local), ra = splitHostPort(remote);
        list.add(new Conn(proto.toUpperCase(Locale.ROOT), la[0], parsePort(la[1]), ra[0], parsePort(ra[1]),
                state, pid, cmd));
    }

    private List<Conn> scanMacNetstat() {
        List<Conn> list = new ArrayList<>();
        for (String line : Util.run(8000, "netstat", "-an")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 5 || !(f[0].startsWith("tcp") || f[0].startsWith("udp"))) continue;
            String[] la = splitDot(f[3]), ra = splitDot(f[4]);
            String state = f[0].startsWith("tcp") && f.length >= 6 ? f[5] : "";
            list.add(new Conn(f[0].startsWith("tcp") ? "TCP" : "UDP", la[0], parsePort(la[1]), ra[0], parsePort(ra[1]),
                    state, -1, ""));
        }
        return list;
    }

    private static String[] splitDot(String s) {
        int i = s.lastIndexOf('.');
        return i < 0 ? new String[]{s, ""} : new String[]{s.substring(0, i), s.substring(i + 1)};
    }

    // ================= 共用 =================
    static String[] splitHostPort(String s) {
        if (s.startsWith("[")) {
            int e = s.indexOf(']');
            return new String[]{s.substring(1, e), e + 2 <= s.length() ? s.substring(e + 2) : ""};
        }
        int i = s.lastIndexOf(':');
        return i < 0 ? new String[]{s, ""} : new String[]{s.substring(0, i), s.substring(i + 1)};
    }

    static int parsePort(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }
}

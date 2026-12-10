package netmon;

import java.util.*;

/** 曾經連線過的遠端主機紀錄。 */
public class HostRecord {
    public final String ip;
    public long firstSeen, lastSeen;
    public int connCount;
    public final Set<Integer> ports = new TreeSet<>();
    public final Set<String> processes = new TreeSet<>();
    public volatile boolean active;

    public HostRecord(String ip) { this.ip = ip; }

    public synchronized String portsString() {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (int p : ports) { if (i++ > 0) sb.append(','); if (i > 12) { sb.append("…"); break; } sb.append(p); }
        return sb.toString();
    }

    public synchronized String processString() { return String.join(", ", processes); }

    public synchronized String serialize() {
        return ip + "\t" + firstSeen + "\t" + lastSeen + "\t" + connCount + "\t"
                + String.join(",", ports.stream().map(String::valueOf).toArray(String[]::new)) + "\t"
                + String.join(",", processes).replace('\t', ' ');
    }

    public static HostRecord parse(String line) {
        String[] f = line.split("\t", -1);
        if (f.length < 6) return null;
        try {
            HostRecord h = new HostRecord(f[0]);
            h.firstSeen = Long.parseLong(f[1]); h.lastSeen = Long.parseLong(f[2]); h.connCount = Integer.parseInt(f[3]);
            for (String p : f[4].split(",")) if (!p.isEmpty()) h.ports.add(Integer.parseInt(p));
            for (String p : f[5].split(",")) if (!p.isEmpty()) h.processes.add(p);
            return h;
        } catch (Exception e) { return null; }
    }

    /** 常見連接埠的服務名稱 */
    public static String serviceName(int port) {
        switch (port) {
            case 20: case 21: return "FTP";
            case 22: return "SSH";
            case 23: return "Telnet";
            case 25: case 587: case 465: return "SMTP 郵件";
            case 53: return "DNS";
            case 67: case 68: return "DHCP";
            case 80: return "HTTP 網頁";
            case 110: case 995: return "POP3 郵件";
            case 123: return "NTP 校時";
            case 137: case 138: case 139: return "NetBIOS";
            case 143: case 993: return "IMAP 郵件";
            case 443: return "HTTPS 網頁";
            case 445: return "SMB 檔案分享";
            case 1900: return "SSDP/UPnP";
            case 3389: return "遠端桌面";
            case 3478: case 3479: case 3480: return "STUN (語音/遊戲)";
            case 5353: return "mDNS";
            case 5222: case 5223: return "XMPP / 推播";
            case 8080: case 8443: return "HTTP 替代";
            case 27015: case 27016: case 27017: case 27018: case 27019: case 27020: return "Steam 遊戲";
            case 3074: return "Xbox Live";
            case 3659: return "EA 遊戲";
            case 5060: case 5061: return "SIP 語音";
            case 1935: return "RTMP 直播";
            case 9100: return "印表機";
            case 631: return "IPP 印表機";
            case 62078: return "iPhone 同步";
            default: return "";
        }
    }
}

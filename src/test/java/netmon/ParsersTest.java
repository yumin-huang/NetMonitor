package netmon;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** 以真實的 Windows（繁中 / 簡中 / 英文）與 Linux 指令輸出樣本，驗證解析邏輯。 */
class ParsersTest {

    @Test
    void pingTraditionalChinese() {
        List<String> out = Arrays.asList(
                "Ping 8.8.8.8 (使用 32 位元組的資料):",
                "回覆自 8.8.8.8: 位元組=32 時間=12ms TTL=117",
                "",
                "8.8.8.8 的 Ping 統計資料:",
                "    封包: 已傳送 = 1，已收到 = 1, 已遺失 = 0 (0% 遺失)，",
                "大約的來回時間 (毫秒):",
                "    最小值 = 12ms，最大值 = 12ms，平均 = 12ms");
        assertEquals(12.0, Pinger.parsePingOutput(out), 0.001);
    }

    @Test
    void pingSubMillisecond() {
        assertEquals(0.5, Pinger.parsePingOutput(List.of("回覆自 192.168.1.1: 位元組=32 時間<1ms TTL=64")), 0.001);
    }

    @Test
    void pingTimeoutAndTtlExpired() {
        assertTrue(Double.isNaN(Pinger.parsePingOutput(List.of("要求等候逾時。", "    封包: 已傳送 = 1，已收到 = 0, 已遺失 = 1 (100% 遺失)，"))));
        assertTrue(Double.isNaN(Pinger.parsePingOutput(List.of("回覆自 10.0.0.1: 傳輸過程中 TTL 過期。"))));
        assertTrue(Double.isNaN(Pinger.parsePingOutput(List.of("Reply from 10.0.0.1: TTL expired in transit."))));
    }

    @Test
    void pingOtherLocales() {
        assertEquals(14.0, Pinger.parsePingOutput(List.of("Reply from 8.8.8.8: bytes=32 time=14ms TTL=117")), 0.001);
        assertEquals(12.0, Pinger.parsePingOutput(List.of("来自 8.8.8.8 的回复: 字节=32 时间=12ms TTL=117")), 0.001);
        assertEquals(13.4, Pinger.parsePingOutput(List.of("64 bytes from 8.8.8.8: icmp_seq=1 ttl=117 time=13.4 ms")), 0.001);
        assertEquals(9.0, Pinger.parsePingOutput(List.of("Antwort von 8.8.8.8: Bytes=32 Zeit=9ms TTL=117")), 0.001);
    }

    @Test
    void netstatChinese() {
        List<String> out = Arrays.asList(
                "使用中連線", "",
                "  協定   本機位址               外部位址               狀態           PID",
                "  TCP    0.0.0.0:135            0.0.0.0:0              LISTENING       1060",
                "  TCP    192.168.1.10:52345     142.250.66.78:443      ESTABLISHED     8812",
                "  TCP    [::]:445               [::]:0                 LISTENING       4",
                "  TCP    [2001:db8::5]:50001    [2404:6800:4008::200e]:443  ESTABLISHED  8812",
                "  UDP    0.0.0.0:5353           *:*                                    2340",
                "  UDP    [fe80::1%12]:1900      *:*                                    3100");
        List<ConnectionScanner.Conn> c = ConnectionScanner.parseWindowsNetstat(out, Map.of(8812, "chrome.exe"));
        assertEquals(6, c.size());
        assertFalse(c.get(0).hasRemote());
        ConnectionScanner.Conn est = c.get(1);
        assertEquals("142.250.66.78", est.remoteIp);
        assertEquals(443, est.remotePort);
        assertEquals("ESTABLISHED", est.state);
        assertEquals("chrome.exe", est.process);
        assertTrue(est.hasRemote());
        assertEquals("2404:6800:4008::200e", c.get(3).remoteIp);
        assertEquals("UDP", c.get(4).proto);
        assertEquals(2340, c.get(4).pid);
        assertEquals("fe80::1", c.get(5).localIp);
        assertEquals(1900, c.get(5).localPort);
    }

    @Test
    void tasklist() {
        Map<Integer, String> m = ConnectionScanner.parseTasklist(List.of(
                "\"System Idle Process\",\"0\",\"Services\",\"0\",\"8 K\"",
                "\"chrome.exe\",\"8812\",\"Console\",\"1\",\"245,320 K\""));
        assertEquals("chrome.exe", m.get(8812));
        assertEquals(2, m.size());
    }

    @Test
    void routePrint() {
        List<String> out = Arrays.asList(
                "IPv4 路由表", "===========================================================================",
                "使用中的路由:",
                "網路目的地             網路遮罩            閘道                介面      計量",
                "          0.0.0.0          0.0.0.0         10.8.0.1         10.8.0.6    257",
                "          0.0.0.0          0.0.0.0      192.168.1.1     192.168.1.10     35",
                "===========================================================================",
                "固定路由:", "  無");
        assertEquals("192.168.1.1", NetInfo.parseRoutePrint(out));
    }

    @Test
    void arpChinese() {
        List<NetInfo.ArpEntry> l = NetInfo.parseArp(Arrays.asList(
                "介面: 192.168.1.10 --- 0xc",
                "  網際網路網址          實體位址               類型",
                "  192.168.1.1           a4-2b-b0-12-34-56     動態",
                "  192.168.1.255         ff-ff-ff-ff-ff-ff     靜態",
                "  224.0.0.22            01-00-5e-00-00-16     靜態"));
        assertEquals(1, l.size());
        assertEquals("192.168.1.1", l.get(0).ip);
        assertEquals("A4:2B:B0:12:34:56", l.get(0).mac);
    }

    @Test
    void arpMac() {
        List<NetInfo.ArpEntry> l = NetInfo.parseArp(List.of("? (192.168.1.1) at a4:2b:b0:2:34:5 on en0 ifscope [ethernet]"));
        assertEquals(1, l.size());
        assertEquals("A4:2B:B0:02:34:05", l.get(0).mac);
    }

    @Test
    void netshWlanChinese() {
        NetInfo.WifiInfo w = NetInfo.parseNetshWlan(Arrays.asList(
                "系統上有 1 個介面:", "",
                "    名稱                   : Wi-Fi",
                "    描述                   : Intel(R) Wi-Fi 6 AX201 160MHz",
                "    狀態                   : 已連線",
                "    SSID                   : MyHome-5G",
                "    BSSID                  : aa:bb:cc:dd:ee:ff",
                "    無線電波類型           : 802.11ax",
                "    頻帶                   : 5 GHz",
                "    通道                   : 149",
                "    接收速率 (Mbps)        : 1201",
                "    傳輸速率 (Mbps)        : 960",
                "    訊號                   : 92%",
                "    設定檔                 : MyHome-5G"));
        assertTrue(w.connected);
        assertEquals("MyHome-5G", w.ssid);
        assertEquals(92, w.signal);
        assertEquals("149", w.channel);
        assertEquals("5 GHz", w.band);
        assertEquals("802.11ax", w.radio);
        assertEquals("1201", w.rxRate);
        assertEquals("960", w.txRate);
    }

    @Test
    void netshWlanEnglishDisconnected() {
        NetInfo.WifiInfo w = NetInfo.parseNetshWlan(List.of("    Name                   : Wi-Fi", "    State                  : disconnected"));
        assertFalse(w.connected);
        assertEquals(-1, w.signal);
    }

    @Test
    void linuxProcHex() {
        assertEquals("127.0.0.1", ConnectionScanner.hexToIp("0100007F"));
        assertEquals("192.168.1.10", ConnectionScanner.hexToIp("0A01A8C0"));
        assertEquals("::1", Util.normalizeIp(java.net.InetAddress.getLoopbackAddress() instanceof java.net.Inet6Address ? "::1" : "::1"));
        assertEquals("0:0:0:0:0:0:0:1", ConnectionScanner.hexToIp("00000000000000000000000001000000"));
    }

    @Test
    void hostPort() {
        assertArrayEquals(new String[]{"1.2.3.4", "443"}, ConnectionScanner.splitHostPort("1.2.3.4:443"));
        assertArrayEquals(new String[]{"::1", "80"}, ConnectionScanner.splitHostPort("[::1]:80"));
        assertArrayEquals(new String[]{"*", "*"}, ConnectionScanner.splitHostPort("*:*"));
    }

    @Test
    void privateIps() {
        assertTrue(Util.isPrivateOrLocal("192.168.1.1"));
        assertTrue(Util.isPrivateOrLocal("10.0.0.1"));
        assertTrue(Util.isPrivateOrLocal("100.64.1.1"));
        assertTrue(Util.isPrivateOrLocal("fe80::1"));
        assertTrue(Util.isPrivateOrLocal("fd00::1"));
        assertFalse(Util.isPrivateOrLocal("8.8.8.8"));
        assertFalse(Util.isPrivateOrLocal("2404:6800:4008::200e"));
        assertEquals("1.2.3.4", Util.normalizeIp("::ffff:1.2.3.4"));
    }

    @Test
    void ipApiJson() {
        String json = "[{\"status\":\"success\",\"country\":\"Japan\",\"countryCode\":\"JP\",\"regionName\":\"Tokyo\",\"city\":\"Tokyo\","
                + "\"isp\":\"Google LLC\",\"org\":\"Google Cloud (asia-northeast1)\",\"as\":\"AS15169 Google LLC\",\"lat\":35.6895,\"lon\":139.692,\"query\":\"34.84.1.1\"},"
                + "{\"status\":\"fail\",\"message\":\"private range\",\"query\":\"10.0.0.1\"}]";
        List<Map<String, String>> l = GeoService.MiniJson.parseObjects(json);
        assertEquals(2, l.size());
        GeoService.GeoInfo g = GeoService.fromMap(l.get(0));
        assertTrue(g.ok);
        assertEquals("34.84.1.1", g.ip);
        assertEquals("Japan / Tokyo", g.location());
        assertEquals(35.6895, g.lat, 1e-6);
        assertEquals("Google LLC (Google Cloud (asia-northeast1))", g.owner());
        assertFalse(GeoService.fromMap(l.get(1)).ok);
        assertEquals("台北 \"x\"", GeoService.MiniJson.parseObjects("{\"city\":\"\\u53f0\\u5317 \\\"x\\\"\"}").get(0).get("city"));
    }

    @Test
    void pingStatsAndMos() {
        PingTarget t = new PingTarget("x", "ICMP", 10);
        for (double v : new double[]{10, 20, Double.NaN, 10, 20}) t.add(v);
        PingTarget.Stats s = t.stats();
        assertEquals(5, s.sent);
        assertEquals(1, s.lost);
        assertEquals(20.0, s.lossPct, 1e-9);
        assertEquals(15.0, s.avg, 1e-9);
        assertEquals(10.0, s.jitter, 1e-9); // |20-10| 與 |20-10|，遺失處斷開
        assertTrue(PingTarget.mos(20, 2, 0) > 4.3);
        assertTrue(PingTarget.mos(300, 50, 10) < 2.6);
    }

    @Test
    void speedStats() {
        double[] s = SpeedTest.stats(Arrays.asList(10.0, 12.0, Double.NaN, 14.0));
        assertEquals(12.0, s[0], 1e-9);
        assertEquals(25.0, s[2], 1e-9);
        SpeedTest.Result r = new SpeedTest.Result();
        r.idleLatency = 15; r.loadedDown = 18; r.loadedUp = 16;
        assertEquals("A+", r.bloatGrade());
        r.loadedDown = 250;
        assertEquals("D", r.bloatGrade());
    }

    @Test
    void physics() {
        double km = NetInfo.distanceKm(25.04, 121.56, 35.68, 139.69); // 台北 → 東京
        assertEquals(2100, km, 100);
        assertEquals(31.5, NetInfo.minRttMs(2100), 0.5);
    }

    @Test
    void lanRange() throws Exception {
        java.net.NetworkInterface lo = java.net.NetworkInterface.getByInetAddress(java.net.InetAddress.getByName("127.0.0.1"));
        java.net.InterfaceAddress ia = null;
        for (java.net.InterfaceAddress a : lo.getInterfaceAddresses()) if (a.getAddress() instanceof java.net.Inet4Address) ia = a;
        assertNotNull(ia);
        List<String> r = LanScanner.range(ia); // /8 會被限制為 /22
        assertEquals(1022, r.size());
    }
}

package netmon;

import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 「我的網路為什麼卡？」診斷引擎。
 * 把路徑分段測試：本機→路由器→電信商→網際網路→遊戲伺服器，再加上頻寬與滿載延遲，
 * 最後以白話說明問題出在哪一段，並特別區分「延遲問題」與「頻寬問題」。
 */
public class Diagnosis {
    public enum Level { GOOD, INFO, WARN, BAD }

    public static class Finding {
        public final Level level; public final String title, detail, advice;
        Finding(Level l, String t, String d, String a) { level = l; title = t; detail = d; advice = a; }
    }

    public static class Segment {
        public final String name, desc; public String host = "";
        public double avg = Double.NaN, min = Double.NaN, max = Double.NaN, jitter = Double.NaN, loss = Double.NaN;
        public boolean tested;
        Segment(String n, String d) { name = n; desc = d; }
        public boolean ok() { return tested && !Double.isNaN(avg); }
    }

    public static class Options {
        public String gameServer = "";
        public boolean speedTest = true;
        public int probes = 40;
    }

    public interface Log { void log(String s); void progress(double f); }

    public static class Report {
        public final List<Segment> segments = new ArrayList<>();
        public final List<Finding> findings = new ArrayList<>();
        public SpeedTest.Result speed;
        public NetInfo.WifiInfo wifi;
        public String connType = "未知", linkSpeed = "";
        public boolean isWifi;
        public GeoService.GeoInfo me, server;
        public double serverKm = Double.NaN;
        public String headline = "";
        public String explanation = "";
        public long time = System.currentTimeMillis();
    }

    public Report run(Options opt, Log log, AtomicBoolean cancel) {
        Report r = new Report();
        Segment sGw = new Segment("① 電腦 → 路由器", "家裡的網路（Wi-Fi 或網路線）");
        Segment sIsp = new Segment("② 路由器 → 電信商", "你家到網路業者（中華電信、凱擘等）的第一站");
        Segment sNet = new Segment("③ 電信商 → 網際網路", "到大型公共伺服器（Cloudflare / Google）");
        Segment sGame = new Segment("④ → 遊戲伺服器", "到你指定的遊戲伺服器");
        r.segments.addAll(Arrays.asList(sGw, sIsp, sNet, sGame));

        // ---- 1. 連線方式 ----
        log.log("檢查連線方式…");
        detectConnection(r);
        log.log("連線方式：" + r.connType + (r.linkSpeed.isEmpty() ? "" : "，連結速度 " + r.linkSpeed));
        if (r.isWifi) {
            r.wifi = NetInfo.wifiInfo();
            if (r.wifi.signal >= 0) log.log("Wi-Fi 訊號強度：" + r.wifi.signal + "%" + (r.wifi.band.isEmpty() ? "" : "，頻帶 " + r.wifi.band));
        }
        log.progress(0.05);
        if (cancel.get()) return r;

        // ---- 2. 找出閘道與電信商第一站 ----
        String gw = NetInfo.defaultGateway();
        sGw.host = gw == null ? "" : gw;
        log.log("預設閘道（路由器）：" + (gw == null ? "找不到" : gw));
        log.log("尋找電信商的第一個節點（路由追蹤）…");
        String ispHop = findIspHop(log);
        sIsp.host = ispHop == null ? "" : ispHop;
        log.log("電信商節點：" + (ispHop == null ? "找不到（可能被阻擋 ICMP）" : ispHop));
        log.progress(0.15);
        if (cancel.get()) return r;

        // ---- 3. 同時對各段做連續 ping ----
        String game = opt.gameServer == null ? "" : opt.gameServer.trim();
        if (!game.isEmpty()) {
            try { sGame.host = InetAddress.getByName(game).getHostAddress(); } catch (Exception e) { log.log("無法解析遊戲伺服器：" + game); }
        }
        sNet.host = "1.1.1.1";
        log.log("開始連續測試延遲、抖動、封包遺失（約 " + (opt.probes / 4) + " 秒）…");
        ExecutorService pool = Executors.newFixedThreadPool(5);
        Map<Segment, Future<double[]>> fs = new LinkedHashMap<>();
        for (Segment s : Arrays.asList(sGw, sIsp, sNet, sGame)) {
            if (s.host.isEmpty()) continue;
            fs.put(s, pool.submit(() -> series(s.host, opt.probes, 250, cancel)));
        }
        Future<double[]> google = pool.submit(() -> series("8.8.8.8", opt.probes, 250, cancel));
        for (int i = 0; i < opt.probes && !cancel.get(); i++) {
            try { Thread.sleep(250); } catch (InterruptedException ignored) {}
            log.progress(0.15 + 0.35 * i / opt.probes);
        }
        for (Map.Entry<Segment, Future<double[]>> e : fs.entrySet()) {
            try { apply(e.getKey(), e.getValue().get(30, TimeUnit.SECONDS)); } catch (Exception ignored) {}
        }
        try {
            double[] g = google.get(30, TimeUnit.SECONDS);
            if (!sNet.ok() || (!Double.isNaN(g[0]) && g[0] < sNet.avg)) { apply(sNet, g); sNet.host = "8.8.8.8"; }
        } catch (Exception ignored) {}
        pool.shutdownNow();
        for (Segment s : r.segments) {
            if (s.tested) log.log(String.format("%s [%s]：平均 %s，抖動 %s，遺失 %.1f%%", s.name, s.host,
                    Util.formatMs(s.avg), Util.formatMs(s.jitter), s.loss));
        }
        log.progress(0.5);
        if (cancel.get()) return r;

        // ---- 4. 地理位置（遊戲伺服器有多遠）----
        if (Settings.geoOnline()) {
            r.me = AppContext.get().publicInfo != null ? AppContext.get().publicInfo : NetInfo.publicInfo();
            if (!sGame.host.isEmpty() && !Util.isPrivateOrLocal(sGame.host)) {
                r.server = GeoService.get().lookupNow(sGame.host);
                if (r.me != null && r.server != null && !Double.isNaN(r.me.lat) && !Double.isNaN(r.server.lat)) {
                    r.serverKm = NetInfo.distanceKm(r.me.lat, r.me.lon, r.server.lat, r.server.lon);
                    log.log(String.format("遊戲伺服器位置：%s，距離你約 %.0f 公里", r.server.location(), r.serverKm));
                }
            }
        }

        // ---- 5. DNS ----
        log.log("測試 DNS 查詢速度…");
        double dns = dnsTime();
        log.log("DNS 查詢時間：" + Util.formatMs(dns));
        log.progress(0.55);

        // ---- 6. 頻寬與滿載延遲 ----
        if (opt.speedTest && !cancel.get()) {
            log.log("開始測試頻寬與滿載延遲（約 25 秒，會暫時佔滿網路）…");
            r.speed = new SpeedTest().run((phase, mbps, f, lat) -> {
                double base = phase.equals("idle") ? 0 : phase.equals("download") ? 0.15 : 0.6;
                double span = phase.equals("idle") ? 0.15 : 0.4;
                log.progress(0.55 + 0.45 * Math.min(1, base + span * f));
            }, cancel, 10, 8);
            if (r.speed.error == null) {
                log.log(String.format("下載 %.1f Mbps、上傳 %.1f Mbps；閒置延遲 %s，下載中延遲 %s，上傳中延遲 %s（Bufferbloat 等級 %s）",
                        r.speed.downMbps, r.speed.upMbps, Util.formatMs(r.speed.idleLatency), Util.formatMs(r.speed.loadedDown),
                        Util.formatMs(r.speed.loadedUp), r.speed.bloatGrade()));
            } else log.log("頻寬測試失敗：" + r.speed.error);
        }
        log.progress(1);
        analyze(r, dns, opt);
        return r;
    }

    // =====================================================================
    public static void detectConnection(Report r) {
        List<netmon.win.WinNative.IfStat> st = netmon.win.WinNative.interfaces();
        if (st != null) {
            netmon.win.WinNative.IfStat best = null;
            for (netmon.win.WinNative.IfStat s : st) {
                if (!s.hardware || s.operStatus != 1 || s.type == 24) continue;
                if (best == null || s.rx + s.tx > best.rx + best.tx) best = s;
            }
            if (best != null) {
                r.connType = best.typeName() + " — " + best.alias;
                r.isWifi = best.isWifi();
                if (best.speedRx > 0) r.linkSpeed = Util.formatBits(best.speedRx / 8.0).replace(".00", "");
                return;
            }
        }
        // 其他系統：依介面名稱判斷
        try {
            for (java.net.NetworkInterface ni : Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual() || !ni.getInetAddresses().hasMoreElements()) continue;
                String n = (ni.getName() + " " + ni.getDisplayName()).toLowerCase(Locale.ROOT);
                if (n.startsWith("wl") || n.contains("wi-fi") || n.contains("wireless") || n.contains("wlan")) {
                    r.connType = "Wi-Fi — " + ni.getName(); r.isWifi = true; return;
                }
                if (n.startsWith("eth") || n.startsWith("en") || n.contains("ethernet")) {
                    r.connType = "有線網路 — " + ni.getName();
                }
            }
        } catch (Exception ignored) {}
        if (Util.isLinux() && NetInfo.wifiInfo().connected) { r.isWifi = true; r.connType = "Wi-Fi"; }
    }

    private String findIspHop(Log log) {
        Mtr m = new Mtr("1.1.1.1", 8);
        m.runRounds(2);
        m.stop();
        for (Mtr.Hop h : m.hops()) {
            if (!h.ip.isEmpty() && !Util.isPrivateOrLocal(h.ip)) return h.ip;
        }
        return null;
    }

    private double[] series(String host, int n, int intervalMs, AtomicBoolean cancel) {
        List<Double> v = new ArrayList<>();
        for (int i = 0; i < n && !cancel.get(); i++) {
            long t0 = System.currentTimeMillis();
            v.add(Pinger.probe(host, "ICMP", 1000));
            long w = intervalMs - (System.currentTimeMillis() - t0);
            if (w > 0) { try { Thread.sleep(w); } catch (InterruptedException e) { break; } }
        }
        double min = Double.NaN, max = Double.NaN;
        for (double x : v) if (!Double.isNaN(x)) { min = Double.isNaN(min) ? x : Math.min(min, x); max = Double.isNaN(max) ? x : Math.max(max, x); }
        double[] s = SpeedTest.stats(v);
        return new double[]{s[0], s[1], s[2], min, max};
    }

    private void apply(Segment s, double[] v) {
        s.tested = true; s.avg = v[0]; s.jitter = v[1]; s.loss = v[2]; s.min = v[3]; s.max = v[4];
    }

    private double dnsTime() {
        String[] names = {"www.wikipedia.org", "www.github.com", "www.apple.com", "www.bing.com"};
        double best = Double.NaN;
        for (String n : names) {
            long t0 = System.nanoTime();
            try {
                InetAddress.getAllByName(n);
                double ms = (System.nanoTime() - t0) / 1e6;
                best = Double.isNaN(best) ? ms : Math.min(best, ms);
            } catch (Exception ignored) {}
        }
        return best;
    }

    // =====================================================================
    private void analyze(Report r, double dns, Options opt) {
        List<Finding> f = r.findings;
        Segment gw = r.segments.get(0), isp = r.segments.get(1), net = r.segments.get(2), game = r.segments.get(3);
        String problem = null;

        // ---- ① 家中網路 ----
        if (gw.ok()) {
            boolean bad = gw.loss >= 2 || gw.jitter >= 10 || gw.avg >= 20;
            boolean warn = gw.loss > 0 || gw.jitter >= 4 || gw.avg >= 8;
            String d = String.format("到路由器平均 %s、最高 %s、抖動 %s、遺失 %.1f%%。正常的有線網路應該 < 2 ms 且幾乎沒有抖動；Wi-Fi 通常 2~10 ms。",
                    Util.formatMs(gw.avg), Util.formatMs(gw.max), Util.formatMs(gw.jitter), gw.loss);
            if (bad || warn) {
                String advice = r.isWifi
                        ? "這段只跟「你家」有關，跟網速方案無關。建議：① 打遊戲盡量改用網路線；② 靠近路由器、避開牆壁與微波爐；③ 改連 5GHz（或 6GHz）頻段；④ 減少同時連線的裝置；⑤ 重新開機路由器。"
                        : "有線網路到路由器應該非常穩定。建議：① 更換網路線（Cat5e 以上）並確認接頭；② 換一個路由器連接埠；③ 重新開機路由器；④ 檢查網卡驅動程式。";
                f.add(new Finding(bad ? Level.BAD : Level.WARN, "家裡的網路（電腦 → 路由器）不穩定", d, advice));
                if (bad) problem = r.isWifi ? "家裡的 Wi-Fi 不穩定" : "家裡的有線網路不穩定";
            } else f.add(new Finding(Level.GOOD, "家裡的網路（電腦 → 路由器）很穩定", d, ""));
        } else if (gw.tested) {
            f.add(new Finding(Level.INFO, "路由器不回應 ping", "部分路由器會關閉 ping 回應，這不一定代表有問題。", ""));
        }

        if (r.wifi != null && r.wifi.signal >= 0) {
            if (r.wifi.signal < 50) f.add(new Finding(Level.BAD, "Wi-Fi 訊號很弱（" + r.wifi.signal + "%）",
                    "訊號弱會造成重傳，導致延遲忽高忽低（抖動）與封包遺失，即使網速方案再快也沒用。", "靠近路由器、加裝 Mesh 節點，或直接改用網路線。"));
            else if (r.wifi.signal < 75) f.add(new Finding(Level.WARN, "Wi-Fi 訊號普通（" + r.wifi.signal + "%）", "訊號還可以，但不算理想。", "打遊戲時建議使用網路線或 5GHz 頻段。"));
            else f.add(new Finding(Level.GOOD, "Wi-Fi 訊號良好（" + r.wifi.signal + "%）", "", ""));
        }

        // ---- ② 電信商 ----
        if (isp.ok() && gw.ok()) {
            double add = isp.avg - gw.avg;
            boolean bad = isp.loss >= 3 && isp.loss > gw.loss + 2 || isp.jitter >= 15 && isp.jitter > gw.jitter * 2 || add >= 30;
            String d = String.format("到電信商第一個節點 %s：平均 %s、抖動 %s、遺失 %.1f%%（比路由器多 %s）。", isp.host,
                    Util.formatMs(isp.avg), Util.formatMs(isp.jitter), isp.loss, Util.formatMs(Math.max(0, add)));
            if (bad) {
                f.add(new Finding(Level.BAD, "你家到電信商之間有問題", d,
                        "家裡網路正常，但到電信商就變差，問題可能在數據機/光纖盒、線路或業者端。建議：重開數據機；若持續發生，把這份報告提供給網路業者客服。\n（註：部分業者節點會降低 ping 的優先順序，若只有遺失而後面各段都正常，可忽略。）"));
                if (problem == null) problem = "你家到電信商之間的線路";
            } else f.add(new Finding(Level.GOOD, "到電信商的連線正常", d, ""));
        }

        // ---- ③ 網際網路 ----
        if (net.ok()) {
            String d = String.format("到 %s：平均 %s、抖動 %s、遺失 %.1f%%。在台灣到 1.1.1.1 / 8.8.8.8 通常 5~30 ms。",
                    net.host, Util.formatMs(net.avg), Util.formatMs(net.jitter), net.loss);
            boolean bad = net.loss >= 3 || net.jitter >= 20 || net.avg >= 80;
            boolean upstreamOk = (!isp.ok() || isp.loss < 2) && (!gw.ok() || gw.loss < 2);
            if (bad && upstreamOk) {
                f.add(new Finding(Level.WARN, "到網際網路的路線較差", d, "家裡與電信商都正常，可能是業者的國際/骨幹線路壅塞，常見於晚上尖峰時段。可以在不同時段再測一次比較。"));
                if (problem == null) problem = "電信商的骨幹 / 國際線路";
            } else if (!bad) f.add(new Finding(Level.GOOD, "到網際網路的連線正常", d, ""));
        } else {
            f.add(new Finding(Level.BAD, "無法連到網際網路", "1.1.1.1 與 8.8.8.8 都沒有回應。", "檢查網路線、路由器、數據機，或聯絡網路業者。"));
            problem = "無法連上網際網路";
        }

        // ---- ④ 遊戲伺服器 ----
        if (game.tested) {
            if (game.ok()) {
                StringBuilder d = new StringBuilder(String.format("到遊戲伺服器 %s：平均 %s、抖動 %s、遺失 %.1f%%。", game.host,
                        Util.formatMs(game.avg), Util.formatMs(game.jitter), game.loss));
                if (r.server != null && !Double.isNaN(r.serverKm)) {
                    double minRtt = NetInfo.minRttMs(r.serverKm);
                    d.append(String.format("%n伺服器位於「%s」，距離約 %.0f 公里。光在光纖中來回這段距離，物理上最快也要約 %.0f ms。",
                            r.server.location(), r.serverKm, minRtt));
                    if (game.avg > 60 && minRtt > game.avg * 0.4) {
                        f.add(new Finding(Level.WARN, "遊戲延遲高，主要原因是「距離太遠」", d.toString(),
                                "這是物理限制：訊號跑得再快也需要時間。升級網速方案（頻寬）完全沒有幫助。可行的作法：選擇離你較近的伺服器（例如亞洲/台灣/日本/香港伺服器）。"));
                        if (problem == null) problem = "遊戲伺服器距離太遠（物理限制）";
                    } else if (game.avg > 80 && net.ok() && game.avg > net.avg + 50) {
                        f.add(new Finding(Level.WARN, "到遊戲伺服器的路線繞遠路", d.toString(),
                                "你的網路到一般網站很快，但到遊戲伺服器的延遲遠高於距離該有的數值，可能是業者的路由繞道。可用「遊戲分析 → 路由追蹤 (MTR)」找出從哪一站開始變慢；也可考慮遊戲加速器。"));
                        if (problem == null) problem = "到遊戲伺服器的路由";
                    } else f.add(new Finding(game.loss >= 2 || game.jitter >= 15 ? Level.WARN : Level.GOOD, "遊戲伺服器連線", d.toString(), ""));
                } else {
                    f.add(new Finding(game.avg > 100 || game.loss >= 2 ? Level.WARN : Level.GOOD, "遊戲伺服器連線", d.toString(), ""));
                }
            } else {
                f.add(new Finding(Level.INFO, "遊戲伺服器不回應 ping",
                        "很多遊戲伺服器會阻擋 ping，這不代表連不上。可以在「遊戲分析」頁面直接觀察遊戲的實際連線，並用 MTR 測量到伺服器前一站的延遲。", ""));
            }
        }

        // ---- 頻寬與 Bufferbloat ----
        SpeedTest.Result sp = r.speed;
        if (sp != null && sp.error == null && !Double.isNaN(sp.downMbps)) {
            String bloat = sp.bloatGrade();
            String d = String.format("閒置時延遲 %s；下載滿載時 %s；上傳滿載時 %s；增加 %s（等級 %s）。",
                    Util.formatMs(sp.idleLatency), Util.formatMs(sp.loadedDown), Util.formatMs(sp.loadedUp), Util.formatMs(sp.bloatMs()), bloat);
            if (bloat.equals("C") || bloat.equals("D") || bloat.equals("F")) {
                f.add(new Finding(bloat.equals("C") ? Level.WARN : Level.BAD, "網路塞車時延遲暴增（Bufferbloat 等級 " + bloat + "）", d,
                        "這就是「有人在下載 / 看 4K 影片時，打遊戲就卡」的真正原因：路由器的緩衝區塞滿，你的遊戲封包要排隊。\n"
                                + "解法：在路由器開啟 SQM（Smart Queue Management，例如 fq_codel / CAKE）或「遊戲加速 / QoS」功能，並把頻寬上限設為實測值的 85~90%。\n"
                                + "這是頻寬真正會影響遊戲的唯一情境——但問題在「排隊」，不在於頻寬不夠大。"));
                if (problem == null) problem = "網路滿載時延遲暴增（Bufferbloat）";
            } else f.add(new Finding(Level.GOOD, "網路滿載時延遲穩定（Bufferbloat 等級 " + bloat + "）", d, ""));

            String bw = String.format("下載 %.1f Mbps、上傳 %.1f Mbps。", sp.downMbps, sp.upMbps);
            if (sp.downMbps < 5) f.add(new Finding(Level.WARN, "頻寬偏低", bw + "看高畫質影片、下載遊戲會很慢。", "若需要看影片 / 直播，可考慮升級方案。但注意：這不會降低遊戲延遲。"));
            else f.add(new Finding(Level.GOOD, "頻寬充足", bw + "線上遊戲本身通常只需要 0.1~1 Mbps，你的頻寬是遊戲所需的 " + Math.round(sp.downMbps / 1) + " 倍以上，頻寬不是遊戲卡頓的原因。", ""));
            if (r.isWifi && !r.linkSpeed.isEmpty()) {
                f.add(new Finding(Level.INFO, "Wi-Fi 連結速度：" + r.linkSpeed, "這是電腦與路由器之間的無線傳輸速率上限，實際可用約為一半。", ""));
            }
        }

        // ---- DNS ----
        if (!Double.isNaN(dns)) {
            if (dns > 150) f.add(new Finding(Level.WARN, "DNS 查詢較慢（" + Util.formatMs(dns) + "）",
                    "DNS 只影響「開始連線」那一下（例如開網頁、登入遊戲），不影響遊戲進行中的延遲。", "可以改用 1.1.1.1 或 8.8.8.8 等公共 DNS，但不要期待它能降低遊戲 ping。"));
            else f.add(new Finding(Level.GOOD, "DNS 查詢正常（" + Util.formatMs(dns) + "）", "", ""));
        }

        // ---- 網卡錯誤 ----
        List<netmon.win.WinNative.IfStat> st = netmon.win.WinNative.interfaces();
        if (st != null) {
            for (netmon.win.WinNative.IfStat s : st) {
                if (!s.hardware || s.operStatus != 1) continue;
                if (s.rxErrors + s.txErrors > 100) f.add(new Finding(Level.WARN, "網卡「" + s.alias + "」有傳輸錯誤",
                        "接收錯誤 " + s.rxErrors + "、傳送錯誤 " + s.txErrors + "。", "可能是網路線品質不良或接觸不良，建議更換網路線。"));
            }
        }

        // ---- 總結 ----
        f.sort(Comparator.comparingInt(x -> -x.level.ordinal()));
        if (problem == null) {
            boolean anyWarn = f.stream().anyMatch(x -> x.level == Level.WARN || x.level == Level.BAD);
            r.headline = anyWarn ? "網路大致正常，有幾個小地方可以改善" : "你的網路狀況良好";
        } else r.headline = "主要問題：" + problem;
        r.explanation = explain(r);
    }

    /** 用使用者自己的數據，解釋延遲與頻寬的差別。 */
    private String explain(Report r) {
        StringBuilder sb = new StringBuilder();
        sb.append("【頻寬 ≠ 延遲】\n");
        sb.append("• 頻寬（網速）= 水管有多粗：一秒能送多少資料。影響下載、看影片畫質。\n");
        sb.append("• 延遲（ping）= 水從這頭流到那頭要多久。影響遊戲反應、視訊通話。\n");
        sb.append("• 抖動 = 延遲忽快忽慢的程度；封包遺失 = 有些水直接漏掉了。這兩個最容易造成遊戲「瞬移、卡頓」。\n\n");
        SpeedTest.Result sp = r.speed;
        Segment net = r.segments.get(2), game = r.segments.get(3);
        if (sp != null && !Double.isNaN(sp.downMbps)) {
            sb.append(String.format("你的下載頻寬是 %.0f Mbps。遊戲每秒大約只傳送 10~100 KB（約 0.1~1 Mbps），", sp.downMbps));
            sb.append("就算頻寬再加倍，遊戲用到的也還是一樣少，所以 ping 不會因此降低。\n");
        }
        Segment ref = game.ok() ? game : net;
        if (ref.ok()) {
            sb.append(String.format("你目前到%s的延遲是 %s。決定這個數字的是：距離、路線、家裡網路的穩定度，以及網路是否塞車（排隊）。\n",
                    game.ok() ? "遊戲伺服器" : "網際網路", Util.formatMs(ref.avg)));
        }
        sb.append("\n延遲參考：< 30 ms 極佳｜30~60 ms 良好｜60~100 ms 可接受｜> 100 ms 競技遊戲會明顯感覺延遲\n");
        sb.append("抖動參考：< 5 ms 極佳｜5~15 ms 尚可｜> 30 ms 容易卡頓\n");
        sb.append("遺失參考：0% 理想｜< 1% 尚可｜> 2% 會出現瞬移、斷線");
        return sb.toString();
    }
}

package netmon.ui;

import netmon.*;

import javax.naming.directory.*;
import javax.net.ssl.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** 工具：網速測試、路由追蹤、DNS 查詢、IP 查詢、連接埠檢測、網站連線分析。 */
public class ToolsPanel extends RefreshPanel {
    private final AppContext ctx = AppContext.get();
    private final JTabbedPane tabs = new JTabbedPane();
    final MtrView mtrView = new MtrView(true);

    public ToolsPanel() {
        super(new BorderLayout(0, 12));
        setBorder(new EmptyBorder(22, 26, 22, 26));
        add(UiUtil.header("工具", "網速測試、路由追蹤、DNS 與 IP 查詢等常用網路工具。"), BorderLayout.NORTH);
        tabs.addTab("網速測試", speedTab());
        tabs.addTab("路由追蹤 (MTR)", pad(mtrView));
        tabs.addTab("DNS 查詢", dnsTab());
        tabs.addTab("IP 查詢", ipTab());
        tabs.addTab("連接埠檢測", portTab());
        tabs.addTab("網站連線分析", httpTab());
        add(tabs, BorderLayout.CENTER);
    }

    public void openMtr(String host) { tabs.setSelectedIndex(1); mtrView.start(host); }

    private static JPanel pad(Component c) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(10, 0, 0, 0));
        p.add(c);
        return p;
    }

    private static JTextArea output() {
        JTextArea a = new JTextArea();
        a.setBackground(Theme.CARD);
        a.setEditable(false);
        a.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        a.setBorder(new EmptyBorder(6, 6, 6, 6));
        return a;
    }

    // ======================= 網速測試 =======================
    private final JLabel speedBig = new JLabel("-");
    private final JLabel speedPhase = new JLabel("按下開始，測試你的頻寬（網速）與滿載延遲");
    private final JProgressBar speedProg = new JProgressBar(0, 1000);
    private final UiUtil.Card sDown = new UiUtil.Card("下載", Glossary.BANDWIDTH), sUp = new UiUtil.Card("上傳", Glossary.BANDWIDTH),
            sIdle = new UiUtil.Card("閒置延遲", Glossary.LATENCY), sLoaded = new UiUtil.Card("滿載延遲", Glossary.BUFFERBLOAT),
            sGrade = new UiUtil.Card("Bufferbloat 等級", Glossary.BUFFERBLOAT);
    private final JEditorPane speedLesson = UiUtil.htmlText(13f);
    private final UiUtil.RowModel histModel = new UiUtil.RowModel(new String[]{"時間", "下載 Mbps", "上傳 Mbps", "閒置延遲", "下載中延遲", "上傳中延遲", "等級"},
            new Class<?>[]{Long.class, Double.class, Double.class, Double.class, Double.class, Double.class, String.class});
    private AtomicBoolean speedCancel;

    private JComponent speedTab() {
        JPanel p = new JPanel(new BorderLayout(0, 12));
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(12, 0, 0, 0));
        RoundPanel hero = new RoundPanel(new BorderLayout(0, 6));
        speedBig.setFont(Theme.font(Font.BOLD, 54f));
        speedBig.setHorizontalAlignment(SwingConstants.CENTER);
        speedPhase.setHorizontalAlignment(SwingConstants.CENTER);
        speedPhase.setForeground(Theme.TEXT2);
        JButton start = new JButton("開始測試");
        UiUtil.primary(start);
        start.addActionListener(e -> runSpeed(start));
        speedProg.setPreferredSize(new Dimension(320, 6));
        JPanel ctr = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 4));
        ctr.setOpaque(false);
        ctr.add(start);
        ctr.add(speedProg);
        hero.add(speedBig, BorderLayout.NORTH);
        hero.add(speedPhase, BorderLayout.CENTER);
        hero.add(ctr, BorderLayout.SOUTH);
        JPanel cards = new JPanel(new GridLayout(1, 5, 12, 12));
        cards.setOpaque(false);
        for (UiUtil.Card c : new UiUtil.Card[]{sDown, sUp, sIdle, sLoaded, sGrade}) cards.add(c);
        JPanel top = new JPanel(new BorderLayout(0, 12));
        top.setOpaque(false);
        top.add(hero, BorderLayout.NORTH);
        top.add(cards, BorderLayout.CENTER);
        RoundPanel lessonCard = new RoundPanel(new BorderLayout(), Theme.RADIUS_MD);
        lessonCard.setFill(Theme.ACCENT_SOFT);
        lessonCard.setRing(false);
        lessonCard.setBorder(new EmptyBorder(12, 16, 12, 16));
        speedLesson.setText("<html><b>網速測試量的是「頻寬」</b>：水管有多粗。它決定下載多快、影片畫質多高，<b>但不決定遊戲的 ping</b>。"
                + "本測試同時量測「滿載延遲」：網路被塞滿時延遲會增加多少——這才是「有人在下載，我打遊戲就卡」的原因。</html>");
        lessonCard.add(speedLesson);
        top.add(lessonCard, BorderLayout.SOUTH);
        p.add(top, BorderLayout.NORTH);
        JTable ht = UiUtil.table(histModel);
        UiUtil.setRenderer(ht, 0, new UiUtil.TimeRenderer());
        for (int c = 3; c <= 5; c++) UiUtil.setRenderer(ht, c, new UiUtil.MsRenderer(60, 150));
        p.add(UiUtil.titled("測試紀錄", new JScrollPane(ht)), BorderLayout.CENTER);
        loadSpeedHistory();
        return p;
    }

    private final File speedFile = new File(Util.dataDir(), "speedtests.tsv");

    private void loadSpeedHistory() {
        List<Object[]> rows = new ArrayList<>();
        for (String line : Util.readLines(speedFile.getPath())) {
            String[] f = line.split("\t");
            if (f.length < 7) continue;
            try {
                rows.add(new Object[]{Long.parseLong(f[0]), Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]),
                        Double.parseDouble(f[4]), Double.parseDouble(f[5]), f[6]});
            } catch (Exception ignored) {}
        }
        Collections.reverse(rows);
        histModel.setRows(rows);
    }

    private void runSpeed(JButton btn) {
        if (speedCancel != null) { speedCancel.set(true); return; }
        speedCancel = new AtomicBoolean(false);
        AtomicBoolean c = speedCancel;
        btn.setText("停止");
        Thread t = new Thread(() -> {
            SpeedTest.Result r = new SpeedTest().run((phase, mbps, f, lat) -> SwingUtilities.invokeLater(() -> {
                switch (phase) {
                    case "idle": speedPhase.setText("測量閒置延遲… " + Util.formatMs(lat)); speedBig.setText(Util.formatMs(lat)); speedProg.setValue((int) (f * 100)); break;
                    case "download": speedPhase.setText("測量下載速度…　目前延遲 " + Util.formatMs(lat)); speedBig.setText(String.format("%.1f Mbps", mbps)); speedProg.setValue(100 + (int) (f * 500)); break;
                    case "upload": speedPhase.setText("測量上傳速度…　目前延遲 " + Util.formatMs(lat)); speedBig.setText(String.format("%.1f Mbps", mbps)); speedProg.setValue(600 + (int) (f * 400)); break;
                    default: break;
                }
            }), c, 10, 8);
            SwingUtilities.invokeLater(() -> {
                speedCancel = null;
                btn.setText("開始測試");
                speedProg.setValue(1000);
                if (r.error != null) { speedPhase.setText("測試失敗：" + r.error); return; }
                if (c.get()) { speedPhase.setText("已取消"); return; }
                speedBig.setText(String.format("↓ %.1f  ↑ %.1f Mbps", r.downMbps, r.upMbps));
                speedPhase.setText("測試完成（伺服器：" + r.server + "）");
                sDown.set(String.format("%.1f Mbps", r.downMbps), Util.formatBytes(r.downMbps * 1e6 / 8) + "/s", null);
                sUp.set(String.format("%.1f Mbps", r.upMbps), Util.formatBytes(r.upMbps * 1e6 / 8) + "/s", null);
                sIdle.set(Util.formatMs(r.idleLatency), "抖動 " + Util.formatMs(r.idleJitter), UiUtil.latencyColor(r.idleLatency));
                double loaded = Math.max(Double.isNaN(r.loadedDown) ? 0 : r.loadedDown, Double.isNaN(r.loadedUp) ? 0 : r.loadedUp);
                sLoaded.set(Util.formatMs(loaded), "下載中 " + Util.formatMs(r.loadedDown) + "／上傳中 " + Util.formatMs(r.loadedUp), UiUtil.latencyColor(loaded));
                String g = r.bloatGrade();
                sGrade.set(g, "滿載時延遲增加 " + Util.formatMs(r.bloatMs()), g.startsWith("A") ? UiUtil.GOOD : g.equals("B") ? UiUtil.WARN : UiUtil.BAD);
                String lesson = String.format("<html>你的頻寬是 <b>%.0f Mbps</b>，線上遊戲大約只需要 1 Mbps——頻寬<b>不是</b>遊戲卡的原因。", r.downMbps);
                lesson += g.startsWith("A") ? "滿載延遲也很穩定，就算家人在看影片，遊戲也不太會受影響。"
                        : "但網路被塞滿時延遲會增加 <b>" + Util.formatMs(r.bloatMs()) + "</b>：這就是「有人在下載，我打遊戲就卡」的原因。建議在路由器開啟 SQM / QoS。";
                speedLesson.setText(lesson + "</html>");
                Settings.set("speed.lastDown", r.downMbps);
                Settings.set("speed.lastUp", r.upMbps);
                try (PrintWriter pw = new PrintWriter(new FileWriter(speedFile, true))) {
                    pw.println(System.currentTimeMillis() + "\t" + r.downMbps + "\t" + r.upMbps + "\t" + r.idleLatency + "\t" + r.loadedDown + "\t" + r.loadedUp + "\t" + g);
                } catch (IOException ignored) {}
                loadSpeedHistory();
            });
        }, "speedtest");
        t.setDaemon(true);
        t.start();
    }

    // ======================= DNS =======================
    private JComponent dnsTab() {
        JTextField name = new JTextField("google.com", 22);
        JTextField server = new JTextField(12);
        server.putClientProperty("JTextField.placeholderText", "DNS 伺服器（選填）");
        JTextArea out = output();
        JButton go = new JButton("查詢");
        UiUtil.primary(go);
        Runnable run = () -> {
            String n = name.getText().trim(), s = server.getText().trim();
            out.setText("查詢中…\n");
            ctx.runAsync(() -> {
                String res = dnsQuery(n, s);
                SwingUtilities.invokeLater(() -> out.setText(res));
            });
        };
        go.addActionListener(e -> run.run());
        name.addActionListener(e -> run.run());
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(10, 0, 0, 0));
        p.add(UiUtil.flow(new JLabel("網域或 IP："), name, server, go, UiUtil.muted("可查 A / AAAA / CNAME / MX / NS / TXT / SOA，輸入 IP 則做反查")), BorderLayout.NORTH);
        p.add(UiUtil.card(new JScrollPane(out)), BorderLayout.CENTER);
        return p;
    }

    static String dnsQuery(String name, String server) {
        StringBuilder sb = new StringBuilder();
        try {
            long t0 = System.nanoTime();
            InetAddress[] all = InetAddress.getAllByName(name);
            sb.append(String.format("系統解析（%.1f ms）：%n", (System.nanoTime() - t0) / 1e6));
            for (InetAddress a : all) sb.append("  ").append(a.getHostAddress()).append('\n');
            if (Util.looksLikeIp(name)) sb.append("反向解析：").append(all[0].getCanonicalHostName()).append('\n');
        } catch (Exception e) {
            sb.append("系統解析失敗：").append(e.getMessage()).append('\n');
        }
        if (Util.looksLikeIp(name)) return sb.toString();
        try {
            Hashtable<String, String> env = new Hashtable<>();
            env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
            env.put("com.sun.jndi.dns.timeout.initial", "2000");
            env.put("com.sun.jndi.dns.timeout.retries", "2");
            if (!server.isEmpty()) env.put("java.naming.provider.url", "dns://" + server);
            DirContext ctx = new InitialDirContext(env);
            long t0 = System.nanoTime();
            Attributes attrs = ctx.getAttributes(name, new String[]{"A", "AAAA", "CNAME", "MX", "NS", "TXT", "SOA", "CAA"});
            sb.append(String.format("%nDNS 記錄（%s，%.1f ms）：%n", server.isEmpty() ? "系統 DNS" : server, (System.nanoTime() - t0) / 1e6));
            for (javax.naming.NamingEnumeration<? extends Attribute> en = attrs.getAll(); en.hasMore(); ) {
                Attribute a = en.next();
                for (int i = 0; i < a.size(); i++) sb.append(String.format("  %-6s %s%n", a.getID(), a.get(i)));
            }
        } catch (Exception e) {
            sb.append("\nDNS 記錄查詢失敗：").append(e.getMessage()).append('\n');
        }
        return sb.toString();
    }

    // ======================= IP 查詢 =======================
    private JComponent ipTab() {
        JTextField ip = new JTextField(22);
        ip.putClientProperty("JTextField.placeholderText", "IP 或網域，留空 = 查詢自己的公網 IP");
        JTextArea out = output();
        JButton go = new JButton("查詢");
        UiUtil.primary(go);
        Runnable run = () -> {
            String q = ip.getText().trim();
            out.setText("查詢中…\n");
            ctx.runAsync(() -> {
                StringBuilder sb = new StringBuilder();
                try {
                    GeoService.GeoInfo g;
                    String target = q;
                    if (q.isEmpty()) { g = NetInfo.publicInfo(); sb.append("你的公網 IP\n"); }
                    else {
                        target = InetAddress.getByName(q).getHostAddress();
                        g = Util.isPrivateOrLocal(target) ? null : GeoService.get().lookupNow(target);
                    }
                    if (g == null) sb.append(Util.isPrivateOrLocal(target) ? target + " 是私有 / 區域網路位址，沒有公開的位置資訊。\n" : "查詢失敗（線上查詢可能已關閉或無法連線）\n");
                    else {
                        sb.append("IP 位址　　：").append(g.ip).append('\n');
                        try { sb.append("主機名稱　：").append(InetAddress.getByName(g.ip).getCanonicalHostName()).append('\n'); } catch (Exception ignored) {}
                        sb.append("國家　　　：").append(g.country).append(" (").append(g.countryCode).append(")\n");
                        sb.append("地區 / 城市：").append(g.region).append(" / ").append(g.city).append('\n');
                        sb.append("網路業者　：").append(g.isp).append('\n');
                        sb.append("組織　　　：").append(g.org).append('\n');
                        sb.append("AS 編號　 ：").append(g.as).append('\n');
                        if (!Double.isNaN(g.lat)) {
                            sb.append(String.format("座標　　　：%.4f, %.4f%n", g.lat, g.lon));
                            GeoService.GeoInfo me = ctx.publicInfo;
                            if (me != null && !Double.isNaN(me.lat) && !q.isEmpty()) {
                                double km = NetInfo.distanceKm(me.lat, me.lon, g.lat, g.lon);
                                sb.append(String.format("與你的距離：約 %,.0f 公里（光速限制下來回至少約 %.0f ms）%n", km, NetInfo.minRttMs(km)));
                            }
                            sb.append("地圖　　　：https://www.openstreetmap.org/?mlat=").append(g.lat).append("&mlon=").append(g.lon).append('\n');
                        }
                        sb.append("\n※ 位置是依 IP 資料庫推估，雲端服務的 IP 可能只代表公司註冊地。");
                    }
                } catch (Exception e) { sb.append("錯誤：").append(e.getMessage()); }
                SwingUtilities.invokeLater(() -> out.setText(sb.toString()));
            });
        };
        go.addActionListener(e -> run.run());
        ip.addActionListener(e -> run.run());
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(10, 0, 0, 0));
        p.add(UiUtil.flow(ip, go, UiUtil.help(Glossary.GEO)), BorderLayout.NORTH);
        p.add(UiUtil.card(new JScrollPane(out)), BorderLayout.CENTER);
        return p;
    }

    // ======================= 連接埠檢測 =======================
    private JComponent portTab() {
        JTextField host = new JTextField("127.0.0.1", 16);
        JTextField ports = new JTextField("21,22,23,25,53,80,110,139,143,443,445,3389,5900,8080,8443", 28);
        UiUtil.RowModel m = new UiUtil.RowModel(new String[]{"連接埠", "狀態", "服務", "回應時間"},
                new Class<?>[]{Integer.class, String.class, String.class, Double.class});
        JTable t = UiUtil.table(m);
        UiUtil.setRenderer(t, 3, new UiUtil.MsRenderer(100, 500));
        JButton go = new JButton("開始檢測");
        UiUtil.primary(go);
        JLabel info = UiUtil.muted(" ");
        AtomicReference<AtomicBoolean> cancel = new AtomicReference<>();
        go.addActionListener(e -> {
            if (cancel.get() != null) { cancel.get().set(true); return; }
            List<Integer> list = parsePorts(ports.getText());
            if (list.isEmpty() || list.size() > 5000) { JOptionPane.showMessageDialog(this, "請輸入 1~5000 個連接埠，例如：80,443,8000-8100"); return; }
            String h = host.getText().trim();
            AtomicBoolean c = new AtomicBoolean(false);
            cancel.set(c);
            go.setText("停止");
            m.setRows(new ArrayList<>());
            List<Object[]> rows = Collections.synchronizedList(new ArrayList<>());
            Thread th = new Thread(() -> {
                ExecutorService pool = Executors.newFixedThreadPool(64);
                AtomicInteger done = new AtomicInteger();
                List<Future<?>> fs = new ArrayList<>();
                for (int p : list) fs.add(pool.submit(() -> {
                    if (c.get()) return;
                    long t0 = System.nanoTime();
                    String st;
                    try (Socket s = new Socket()) { s.connect(new InetSocketAddress(h, p), 1500); st = "● 開啟"; }
                    catch (ConnectException ex) { st = "關閉"; }
                    catch (Exception ex) { st = "無回應（可能被防火牆過濾）"; }
                    double ms = (System.nanoTime() - t0) / 1e6;
                    if (st.startsWith("●") || list.size() <= 100) rows.add(new Object[]{p, st, HostRecord.serviceName(p), st.startsWith("●") ? ms : Double.NaN});
                    int d = done.incrementAndGet();
                    if (d % 20 == 0 || d == list.size()) SwingUtilities.invokeLater(() -> { info.setText("已檢測 " + d + " / " + list.size()); m.setRows(new ArrayList<>(rows)); });
                }));
                for (Future<?> f : fs) { try { f.get(); } catch (Exception ignored) {} }
                pool.shutdownNow();
                SwingUtilities.invokeLater(() -> {
                    cancel.set(null); go.setText("開始檢測");
                    List<Object[]> r = new ArrayList<>(rows);
                    r.sort(Comparator.comparingInt(x -> (Integer) x[0]));
                    m.setRows(r);
                    long open = r.stream().filter(x -> x[1].toString().startsWith("●")).count();
                    info.setText("完成：" + open + " 個開啟（共檢測 " + list.size() + " 個）");
                });
            }, "portscan");
            th.setDaemon(true);
            th.start();
        });
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(10, 0, 0, 0));
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(UiUtil.flow(new JLabel("主機："), host, new JLabel("連接埠："), ports, go), BorderLayout.NORTH);
        top.add(UiUtil.flow(info, UiUtil.muted("　⚠ 請只檢測你自己的電腦、路由器或有權管理的設備。")), BorderLayout.SOUTH);
        p.add(top, BorderLayout.NORTH);
        p.add(UiUtil.card(t), BorderLayout.CENTER);
        return p;
    }

    static List<Integer> parsePorts(String s) {
        TreeSet<Integer> set = new TreeSet<>();
        for (String part : s.split("[,\\s]+")) {
            try {
                if (part.contains("-")) {
                    String[] r = part.split("-");
                    int a = Integer.parseInt(r[0].trim()), b = Integer.parseInt(r[1].trim());
                    for (int i = Math.max(1, a); i <= Math.min(65535, b) && set.size() <= 5001; i++) set.add(i);
                } else if (!part.isEmpty()) {
                    int v = Integer.parseInt(part.trim());
                    if (v >= 1 && v <= 65535) set.add(v);
                }
            } catch (Exception ignored) {}
        }
        return new ArrayList<>(set);
    }

    // ======================= 網站連線分析 =======================
    private JComponent httpTab() {
        JTextField url = new JTextField("https://www.google.com", 30);
        JTextArea out = output();
        JButton go = new JButton("分析");
        UiUtil.primary(go);
        Runnable run = () -> { out.setText("連線中…\n"); String u = url.getText().trim(); ctx.runAsync(() -> { String r = httpTiming(u); SwingUtilities.invokeLater(() -> out.setText(r)); }); };
        go.addActionListener(e -> run.run());
        url.addActionListener(e -> run.run());
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(10, 0, 0, 0));
        p.add(UiUtil.flow(new JLabel("網址："), url, go, UiUtil.muted("拆解開一個網頁的時間：DNS → TCP 連線 → TLS 加密 → 伺服器回應")), BorderLayout.NORTH);
        p.add(UiUtil.card(new JScrollPane(out)), BorderLayout.CENTER);
        return p;
    }

    static String httpTiming(String u) {
        StringBuilder sb = new StringBuilder();
        try {
            if (!u.contains("://")) u = "https://" + u;
            URI uri = new URI(u);
            boolean https = "https".equalsIgnoreCase(uri.getScheme());
            String host = uri.getHost();
            int port = uri.getPort() > 0 ? uri.getPort() : https ? 443 : 80;
            String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
            long t0 = System.nanoTime();
            InetAddress addr = InetAddress.getByName(host);
            long tDns = System.nanoTime();
            Socket raw = new Socket();
            raw.connect(new InetSocketAddress(addr, port), 8000);
            raw.setSoTimeout(10000);
            long tTcp = System.nanoTime();
            Socket s = raw;
            String tlsInfo = "";
            if (https) {
                SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, host, port, true);
                SSLParameters sp = ssl.getSSLParameters();
                sp.setServerNames(Collections.singletonList(new SNIHostName(host)));
                ssl.setSSLParameters(sp);
                ssl.startHandshake();
                tlsInfo = ssl.getSession().getProtocol() + " / " + ssl.getSession().getCipherSuite();
                s = ssl;
            }
            long tTls = System.nanoTime();
            OutputStream os = s.getOutputStream();
            os.write(("GET " + path + " HTTP/1.1\r\nHost: " + host + "\r\nUser-Agent: NetMonitor/" + App.VERSION + "\r\nAccept: */*\r\nConnection: close\r\n\r\n").getBytes("ISO-8859-1"));
            os.flush();
            InputStream in = s.getInputStream();
            int first = in.read();
            long tFirst = System.nanoTime();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            if (first >= 0) head.write(first);
            byte[] buf = new byte[16384];
            long total = first >= 0 ? 1 : 0;
            int n;
            while ((n = in.read(buf)) > 0) { total += n; if (head.size() < 4096) head.write(buf, 0, Math.min(n, 4096 - head.size())); }
            long tEnd = System.nanoTime();
            s.close();
            String status = head.toString("ISO-8859-1").split("\r\n")[0];
            sb.append("網址：").append(u).append("\n伺服器 IP：").append(addr.getHostAddress()).append("\n回應：").append(status).append("\n");
            if (!tlsInfo.isEmpty()) sb.append("加密：").append(tlsInfo).append('\n');
            sb.append('\n');
            double dns = (tDns - t0) / 1e6, tcp = (tTcp - tDns) / 1e6, tls = (tTls - tTcp) / 1e6, ttfb = (tFirst - tTls) / 1e6, dl = (tEnd - tFirst) / 1e6;
            double all = (tEnd - t0) / 1e6;
            bar(sb, "DNS 查詢", dns, all, "把網址轉成 IP");
            bar(sb, "TCP 連線", tcp, all, "≈ 1 次來回延遲（ping）");
            if (https) bar(sb, "TLS 加密", tls, all, "≈ 1~2 次來回延遲");
            bar(sb, "等待回應", ttfb, all, "伺服器處理 + 1 次來回");
            bar(sb, "下載內容", dl, all, Util.formatBytes(total));
            sb.append(String.format("%n總計 %.1f ms%n%n", all));
            sb.append("打開一個網頁需要好幾次「來回」，所以延遲（ping）高的話，網頁會感覺「慢慢才開始載入」；\n   頻寬只影響最後「下載內容」那一段。");
        } catch (Exception e) {
            sb.append("錯誤：").append(e.getClass().getSimpleName()).append(" ").append(e.getMessage());
        }
        return sb.toString();
    }

    private static void bar(StringBuilder sb, String name, double ms, double total, String note) {
        int len = total <= 0 ? 0 : (int) Math.round(ms / total * 40);
        sb.append(String.format("%-6s %8.1f ms  %-40s  %s%n", name, ms, "█".repeat(Math.max(0, len)), note));
    }

    @Override
    public void refresh() { mtrView.refresh(); }
}

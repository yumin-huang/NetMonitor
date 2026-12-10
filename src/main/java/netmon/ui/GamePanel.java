package netmon.ui;

import netmon.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.net.InetAddress;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;

/**
 * 遊戲分析：找出遊戲連到的伺服器（在哪裡、多遠），持續測延遲，用 MTR 找出延遲在哪一段變大，
 * 並顯示「遊戲其實只用了多少頻寬」——用數據說明延遲 ≠ 頻寬。
 */
public class GamePanel extends RefreshPanel {
    private static final Set<String> NOT_GAMES = new HashSet<>(Arrays.asList(
            "chrome.exe", "msedge.exe", "firefox.exe", "opera.exe", "brave.exe", "svchost.exe", "system", "lsass.exe",
            "steamwebhelper.exe", "msedgewebview2.exe", "onedrive.exe", "explorer.exe", "searchhost.exe", "spotify.exe",
            "teams.exe", "ms-teams.exe", "dropbox.exe", "googledrivefs.exe", "code.exe", "java.exe", "javaw.exe", "netmonitor.exe",
            "chrome", "firefox", "safari", "systemd-resolved", "avahi-daemon", "mdnsresponder"));

    private final AppContext ctx = AppContext.get();
    private final JComboBox<String> procBox = new JComboBox<>();
    private final JTextField serverField = new JTextField(16);
    private final UiUtil.Card cServer = new UiUtil.Card("遊戲伺服器", Glossary.GEO);
    private final UiUtil.Card cDist = new UiUtil.Card("距離 / 物理最低延遲", "<b>物理最低延遲</b><br>光在光纖中約每秒 20 萬公里，實際路線約為直線距離的 1.5 倍。這是無論網速多快都無法突破的下限。");
    private final UiUtil.Card cLat = new UiUtil.Card("到伺服器的延遲", Glossary.LATENCY);
    private final UiUtil.Card cJit = new UiUtil.Card("抖動 / 遺失", Glossary.JITTER);
    private final UiUtil.Card cBw = new UiUtil.Card("遊戲使用的頻寬", Glossary.BANDWIDTH);
    private final JEditorPane lesson = UiUtil.htmlText(13f);
    private final UiUtil.RowModel epModel = new UiUtil.RowModel(
            new String[]{"", "遠端位址", "協定", "位置", "ISP / 組織", "封包/秒", "下載速度", "上傳速度", "累計"},
            new Class<?>[]{String.class, String.class, String.class, String.class, String.class, Long.class, Double.class, Double.class, Double.class});
    private final JTable epTable = UiUtil.table(epModel);
    private final MtrView mtr = new MtrView(false);
    private final Map<String, Integer> procKeys = new LinkedHashMap<>();
    private volatile String serverIp = null;
    private volatile PingTarget serverPing;
    private ScheduledExecutorService pingExec;
    private boolean manual = false;
    private int tick;

    public GamePanel() {
        super(new BorderLayout(0, 14));
        setBorder(new EmptyBorder(22, 26, 22, 26));
        JPanel north = new JPanel(new BorderLayout(0, 10));
        north.setOpaque(false);
        north.add(UiUtil.header("遊戲分析", "開著遊戲時來這裡：看看伺服器在哪裡、延遲卡在哪一段——以及你的遊戲其實只用了多少頻寬。"), BorderLayout.NORTH);
        serverField.putClientProperty("JTextField.placeholderText", "或直接輸入伺服器 IP / 網址");
        JButton auto = UiUtil.button("自動偵測遊戲", e -> autoDetect(true));
        UiUtil.primary(auto);
        JButton go = UiUtil.button("分析這個伺服器", e -> { String s = serverField.getText().trim(); if (!s.isEmpty()) { manual = true; setServer(s); } });
        serverField.addActionListener(e -> go.doClick());
        JButton useSel = UiUtil.button("把選取的端點設為伺服器", e -> {
            int r = epTable.getSelectedRow();
            if (r < 0) return;
            String a = (String) epModel.getValueAt(epTable.convertRowIndexToModel(r), 1);
            manual = true;
            setServer(a.startsWith("[") ? a.substring(1, a.indexOf(']')) : a.substring(0, a.lastIndexOf(':')));
        });
        procBox.addActionListener(e -> { manual = false; serverIp = null; });
        north.add(UiUtil.flow(new JLabel("遊戲程式："), procBox, auto, new JLabel("　"), serverField, go, useSel, UiUtil.help(Glossary.MTR)), BorderLayout.CENTER);

        JPanel cards = new JPanel(new GridLayout(1, 5, 12, 12));
        cards.setOpaque(false);
        for (UiUtil.Card c : new UiUtil.Card[]{cServer, cDist, cLat, cJit, cBw}) cards.add(c);
        JPanel cardWrap = new JPanel(new BorderLayout(0, 10));
        cardWrap.setOpaque(false);
        cardWrap.add(cards, BorderLayout.CENTER);
        RoundPanel lessonCard = new RoundPanel(new BorderLayout(), Theme.RADIUS_MD);
        lessonCard.setFill(Theme.ACCENT_SOFT);
        lessonCard.setRing(false);
        lessonCard.setBorder(new EmptyBorder(12, 16, 12, 16));
        lessonCard.add(lesson);
        cardWrap.add(lessonCard, BorderLayout.SOUTH);
        north.add(cardWrap, BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);

        UiUtil.widths(epTable, 24, 190, 50, 200, 220, 70, 100, 100, 100);
        for (int c : new int[]{6, 7}) UiUtil.setRenderer(epTable, c, new UiUtil.BytesRenderer(true));
        UiUtil.setRenderer(epTable, 8, new UiUtil.BytesRenderer(false));
        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
                UiUtil.titled("這個程式的連線端點（★ = 判定為遊戲伺服器）", new JScrollPane(epTable)),
                UiUtil.titled("到伺服器的路由追蹤（MTR）— 找出延遲從哪一站開始變大", mtr));
        sp.setResizeWeight(0.4);
        add(sp, BorderLayout.CENTER);
    }

    // ---------------------------------------------------------------
    private void refreshProcesses() {
        Map<String, Integer> found = new LinkedHashMap<>();
        if (ctx.capture.isRunning()) {
            List<Map.Entry<Integer, PacketCapture.Counter>> l = new ArrayList<>(ctx.capture.byPid.entrySet());
            l.sort((a, b) -> Long.compare(b.getValue().totalPk(), a.getValue().totalPk()));
            for (Map.Entry<Integer, PacketCapture.Counter> e : l) {
                if (e.getKey() <= 0) continue;
                String n = ctx.processName(e.getKey());
                if (!n.isEmpty()) found.putIfAbsent(n + "  [PID " + e.getKey() + "]", e.getKey());
            }
        } else {
            for (ConnectionScanner.Conn c : ctx.connections) {
                if (c.pid > 0 && c.hasRemote() && !c.process.isEmpty() && !Util.isPrivateOrLocal(c.remoteIp))
                    found.putIfAbsent(c.process + "  [PID " + c.pid + "]", c.pid);
            }
        }
        if (!found.keySet().equals(procKeys.keySet())) {
            Object sel = procBox.getSelectedItem();
            procKeys.clear();
            procKeys.putAll(found);
            ActionListenerGuard.run(procBox, () -> {
                procBox.removeAllItems();
                for (String k : found.keySet()) procBox.addItem(k);
                if (sel != null && found.containsKey(sel)) procBox.setSelectedItem(sel);
            });
        }
    }

    /** 自動選擇 UDP 封包量最大、且不像瀏覽器或系統服務的程式。 */
    private void autoDetect(boolean userClicked) {
        if (!ctx.capture.isRunning()) {
            if (userClicked) JOptionPane.showMessageDialog(this,
                    "<html>自動偵測需要「封包擷取」功能（安裝 Npcap）。<br>大部分遊戲使用 UDP，Windows 的連線表看不到 UDP 的遠端伺服器。<br><br>"
                            + "你也可以直接從下拉選單選擇遊戲程式，或手動輸入伺服器位址。</html>");
            return;
        }
        Map<Integer, Long> udpPps = new HashMap<>();
        for (PacketCapture.Endpoint e : ctx.capture.byEndpoint.values()) {
            if (!e.proto.equals("UDP") || e.pid <= 0 || Util.isPrivateOrLocal(e.ip) || e.port == 53 || e.port == 443 || e.port == 123) continue;
            String n = ctx.processName(e.pid).toLowerCase(Locale.ROOT);
            if (NOT_GAMES.contains(n)) continue;
            udpPps.merge(e.pid, e.ratePk, Long::sum);
        }
        int best = -1; long bestPps = 5;
        for (Map.Entry<Integer, Long> e : udpPps.entrySet()) if (e.getValue() > bestPps) { best = e.getKey(); bestPps = e.getValue(); }
        if (best < 0) {
            if (userClicked) JOptionPane.showMessageDialog(this, "目前沒有偵測到遊戲流量。請先進入遊戲對戰（不是在大廳），再按一次「自動偵測遊戲」。");
            return;
        }
        refreshProcesses();
        for (Map.Entry<String, Integer> e : procKeys.entrySet()) if (e.getValue() == best) procBox.setSelectedItem(e.getKey());
        manual = false; serverIp = null;
    }

    private int selectedPid() {
        Object s = procBox.getSelectedItem();
        Integer p = s == null ? null : procKeys.get(s.toString());
        return p == null ? -1 : p;
    }

    private void setServer(String host) {
        ctx.runAsync(() -> {
            String ip;
            try { ip = InetAddress.getByName(host).getHostAddress(); } catch (Exception e) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, "無法解析：" + host)); return;
            }
            if (ip.equals(serverIp)) return;
            serverIp = ip;
            PingTarget t = new PingTarget(ip, "ICMP", 60);
            serverPing = t;
            if (pingExec == null) pingExec = Executors.newSingleThreadScheduledExecutor(r -> { Thread th = new Thread(r, "game-ping"); th.setDaemon(true); return th; });
            pingExec.scheduleAtFixedRate(() -> { if (serverPing == t) t.add(Pinger.probe(ip, "ICMP", 1000)); else throw new RuntimeException("stop"); },
                    0, 1, TimeUnit.SECONDS);
            if (Settings.geoOnline()) ctx.geo.lookupNow(ip);
            SwingUtilities.invokeLater(() -> mtr.start(ip));
        });
    }

    @Override
    public void refresh() {
        tick++;
        if (tick % 3 == 1) refreshProcesses();
        int pid = selectedPid();
        GeoService geo = ctx.geo;

        // 端點列表
        List<Object[]> rows = new ArrayList<>();
        PacketCapture.Endpoint top = null;
        double gameRx = 0, gameTx = 0;
        if (pid > 0 && ctx.capture.isRunning()) {
            for (PacketCapture.Endpoint e : ctx.capture.byEndpoint.values()) {
                if (e.pid != pid) continue;
                gameRx += e.rateRx; gameTx += e.rateTx;
                if (!Util.isPrivateOrLocal(e.ip) && (top == null || score(e) > score(top))) top = e;
            }
            for (PacketCapture.Endpoint e : ctx.capture.byEndpoint.values()) {
                if (e.pid != pid) continue;
                GeoService.GeoInfo g = geo.geo(e.ip);
                rows.add(new Object[]{e == top ? "★" : "", ConnectionScanner.Conn.addr(e.ip, e.port), e.proto,
                        g != null ? g.location() : Util.isPrivateOrLocal(e.ip) ? "區域網路" : "", g != null ? g.owner() : "",
                        e.ratePk, (double) e.rateRx, (double) e.rateTx, (double) (e.rx.sum() + e.tx.sum())});
            }
        } else if (pid > 0) {
            for (ConnectionScanner.Conn c : ctx.connections) {
                if (c.pid != pid || !c.hasRemote()) continue;
                GeoService.GeoInfo g = geo.geo(c.remoteIp);
                rows.add(new Object[]{"", ConnectionScanner.Conn.addr(c.remoteIp, c.remotePort), c.proto,
                        g != null ? g.location() : "", g != null ? g.owner() : "", 0L, 0.0, 0.0, 0.0});
            }
            if (!manual && serverIp == null) {
                for (ConnectionScanner.Conn c : ctx.connections)
                    if (c.pid == pid && c.hasRemote() && !Util.isPrivateOrLocal(c.remoteIp) && c.state.equals("ESTABLISHED")) { setServer(c.remoteIp); break; }
            }
        }
        rows.sort((a, b) -> Long.compare((Long) b[5], (Long) a[5]));
        UiUtil.update(epTable, epModel, rows, 1);
        if (!manual && top != null && top.ratePk >= 5 && !top.ip.equals(serverIp)) setServer(top.ip);

        // 卡片
        String ip = serverIp;
        if (ip == null) {
            cServer.set("-", pid > 0 ? "等待遊戲流量…" : "請選擇遊戲程式或輸入伺服器", null);
            cDist.set("-", " ", null); cLat.set("-", " ", null); cJit.set("-", " ", null);
        } else {
            GeoService.GeoInfo g = geo.geo(ip);
            cServer.set(ip, g == null ? (Util.isPrivateOrLocal(ip) ? "區域網路" : "查詢位置中…") : g.location() + "｜" + g.owner(), null);
            GeoService.GeoInfo me = ctx.publicInfo;
            if (g != null && me != null && !Double.isNaN(g.lat) && !Double.isNaN(me.lat)) {
                double km = NetInfo.distanceKm(me.lat, me.lon, g.lat, g.lon);
                cDist.set(String.format("%,.0f 公里", km), String.format("光速限制：來回至少約 %.0f ms", NetInfo.minRttMs(km)), null);
            } else cDist.set("-", Settings.geoOnline() ? "需要位置資料" : "線上查詢已關閉", null);
            PingTarget t = serverPing;
            if (t != null) {
                PingTarget.Stats s = t.stats();
                if (s.sent >= 3 && s.lost == s.sent) {
                    Mtr m = mtr.mtr();
                    double est = Double.NaN;
                    if (m != null) for (Mtr.Hop h : m.hops()) if (h.recv > 0) est = h.avg();
                    cLat.set(Double.isNaN(est) ? "不回應" : "≈ " + Util.formatMs(est), "伺服器阻擋 ping，數值取自路徑上最後一個回應的節點", Double.isNaN(est) ? null : UiUtil.latencyColor(est));
                    cJit.set("-", "伺服器不回應 ping", null);
                } else {
                    cLat.set(Util.formatMs(s.avg), UiUtil.latencyWord(s.avg) + "　目前 " + Util.formatMs(t.last) + "　最高 " + Util.formatMs(s.max), UiUtil.latencyColor(s.avg));
                    cJit.set(Util.formatMs(s.jitter), String.format("遺失 %.1f%%（最近 %d 次）", s.lossPct, s.sent),
                            s.lossPct >= 2 || s.jitter >= 30 ? UiUtil.BAD : s.lossPct > 0 || s.jitter >= 15 ? UiUtil.WARN : UiUtil.GOOD);
                }
            }
        }
        // 頻寬教學
        double use = (gameRx + gameTx);
        double plan = Settings.getDouble("speed.lastDown", Double.NaN);
        if (pid > 0 && ctx.capture.isRunning()) {
            cBw.set(Util.formatRate(use), "↓ " + Util.formatRate(gameRx) + "　↑ " + Util.formatRate(gameTx), null);
            String planTxt = Double.isNaN(plan) ? "（到「工具 → 網速測試」測一次，這裡就會顯示占你頻寬的比例）"
                    : String.format("只占你 %.0f Mbps 頻寬的 <b>%.3f%%</b>。", plan, use * 8 / 1e6 / plan * 100);
            setLesson(String.format("<html>這個遊戲現在每秒只傳 <b>%s</b>（%s），%s就算把網速升級成兩倍，遊戲也用不到——"
                    + "決定遊戲順不順的是<b>延遲、抖動和封包遺失</b>，也就是上面這些數字。</html>", Util.formatRate(use), Util.formatBits(use), planTxt));
        } else {
            cBw.set("-", ctx.capture.isRunning() ? "請選擇遊戲程式" : "需要 Npcap 才能統計", null);
            setLesson("<html>線上遊戲每秒通常只傳送 10~100 KB（約 0.1~1 Mbps）。決定遊戲順不順的是<b>延遲、抖動和封包遺失</b>，不是網速方案有多快。</html>");
        }
        mtr.refresh();
    }

    private String lastLesson = "";

    private void setLesson(String html) {
        if (html.equals(lastLesson)) return;
        lastLesson = html;
        lesson.setText(html);
    }

    private static double score(PacketCapture.Endpoint e) {
        return e.ratePk * (e.proto.equals("UDP") ? 3 : 1) + e.totalPk() / 1000.0;
    }

    /** 更新下拉選單時暫時移除 listener，避免觸發選取事件。 */
    static final class ActionListenerGuard {
        static void run(JComboBox<?> box, Runnable r) {
            java.awt.event.ActionListener[] ls = box.getActionListeners();
            for (java.awt.event.ActionListener l : ls) box.removeActionListener(l);
            try { r.run(); } finally { for (java.awt.event.ActionListener l : ls) box.addActionListener(l); }
        }
    }
}

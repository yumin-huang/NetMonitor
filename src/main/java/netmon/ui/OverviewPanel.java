package netmon.ui;

import netmon.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/** 總覽：一眼看出目前網路狀況，並以白話說明適合做什麼。 */
public class OverviewPanel extends RefreshPanel {
    private final AppContext ctx = AppContext.get();
    private final UiUtil.Card down = new UiUtil.Card("目前下載", Glossary.THROUGHPUT);
    private final UiUtil.Card up = new UiUtil.Card("目前上傳", Glossary.THROUGHPUT);
    private final UiUtil.Card lat = new UiUtil.Card("延遲（Ping）", Glossary.LATENCY);
    private final UiUtil.Card jit = new UiUtil.Card("抖動", Glossary.JITTER);
    private final UiUtil.Card loss = new UiUtil.Card("封包遺失", Glossary.LOSS);
    private final UiUtil.Card mos = new UiUtil.Card("即時通訊品質", Glossary.MOS);
    private final UiUtil.Card today = new UiUtil.Card("今日用量", null);
    private final UiUtil.Card month = new UiUtil.Card("本月用量", null);
    private final UiUtil.Card conns = new UiUtil.Card("連線", null);
    private final UiUtil.Card pub = new UiUtil.Card("公網 IP / 網路業者", Glossary.GEO);
    private final UiUtil.Card gw = new UiUtil.Card("家裡網路（到路由器）", Glossary.GATEWAY);
    private final UiUtil.Card link = new UiUtil.Card("連線方式", null);
    private final JLabel verdict = new JLabel(" ");
    private final JLabel verdictSub = new JLabel(" ");
    private final Charts.LineChart trafficChart = new Charts.LineChart("即時流量（最近 2 分鐘）", 120, v -> Util.formatRate(v));
    private final Charts.LineChart latChart = new Charts.LineChart("延遲（最近 2 分鐘）", 120, v -> String.format("%.0f ms", v));
    private int tick = 0;
    private String linkText = "偵測中…", linkSub = "";

    public OverviewPanel() {
        super(new BorderLayout(12, 12));
        setBorder(new EmptyBorder(22, 26, 22, 26));

        JPanel banner = new JPanel(new BorderLayout(0, 4));
        banner.setOpaque(false);
        banner.setBorder(new EmptyBorder(0, 2, 6, 2));
        verdict.setFont(Theme.font(Font.BOLD, 26f));
        verdictSub.setFont(Theme.font(Font.PLAIN, 13.5f));
        verdictSub.setForeground(Theme.TEXT2);
        banner.add(verdict, BorderLayout.NORTH);
        banner.add(verdictSub, BorderLayout.CENTER);

        JPanel cards = new JPanel(new GridLayout(2, 6, 12, 12));
        cards.setOpaque(false);
        for (UiUtil.Card c : new UiUtil.Card[]{down, up, lat, jit, loss, mos, today, month, conns, pub, gw, link}) cards.add(c);

        JPanel top = new JPanel(new BorderLayout(12, 12));
        top.setOpaque(false);
        top.add(banner, BorderLayout.NORTH);
        top.add(cards, BorderLayout.CENTER);

        trafficChart.setBinaryScale(true);
        trafficChart.addSeries("下載", Charts.DOWN, ctx.totalRx, true);
        trafficChart.addSeries("上傳", Charts.UP, ctx.totalTx, true);
        JPanel charts = new JPanel(new GridLayout(1, 2, 12, 12));
        charts.setOpaque(false);
        charts.add(trafficChart);
        charts.add(latChart);

        add(top, BorderLayout.NORTH);
        add(charts, BorderLayout.CENTER);
        ctx.runAsync(this::detectLink);
    }

    private void detectLink() {
        Diagnosis.Report r = new Diagnosis.Report();
        Diagnosis.detectConnection(r);
        String t = r.connType;
        int dash = t.indexOf(" — ");
        linkText = dash > 0 ? t.substring(0, dash) : t;
        linkSub = (dash > 0 ? t.substring(dash + 3) : "") + (r.linkSpeed.isEmpty() ? "" : "，" + r.linkSpeed);
        if (r.isWifi) {
            NetInfo.WifiInfo w = NetInfo.wifiInfo();
            if (w.signal >= 0) linkSub = (w.ssid.isEmpty() ? "" : w.ssid + "，") + "訊號 " + w.signal + "%" + (r.linkSpeed.isEmpty() ? "" : "，" + r.linkSpeed);
        }
    }

    private PingTarget mainTarget() {
        for (PingTarget t : ctx.targets) if (!t.host.equals("閘道")) return t;
        return ctx.targets.isEmpty() ? null : ctx.targets.get(0);
    }

    @Override
    public void refresh() {
        tick++;
        down.set(Util.formatRate(ctx.rateRx), Util.formatBits(ctx.rateRx) + "　峰值 " + Util.formatRate(ctx.peakRx), Charts.DOWN);
        up.set(Util.formatRate(ctx.rateTx), Util.formatBits(ctx.rateTx) + "　峰值 " + Util.formatRate(ctx.peakTx), Charts.UP);

        PingTarget t = mainTarget();
        PingTarget.Stats s = t == null ? null : t.stats();
        if (s != null) {
            lat.set(Util.formatMs(s.avg), "到 " + t.host + "，" + UiUtil.latencyWord(s.avg) + "（最低 " + Util.formatMs(s.min) + "）", UiUtil.latencyColor(s.avg));
            jit.set(Util.formatMs(s.jitter), s.jitter < 5 ? "穩定" : s.jitter < 15 ? "尚可" : s.jitter < 30 ? "不太穩定" : "很不穩定",
                    Double.isNaN(s.jitter) ? null : s.jitter < 15 ? UiUtil.GOOD : s.jitter < 30 ? UiUtil.WARN : UiUtil.BAD);
            loss.set(String.format("%.1f %%", s.lossPct), "最近 " + s.sent + " 次探測遺失 " + s.lost + " 次",
                    s.lossPct == 0 ? UiUtil.GOOD : s.lossPct < 2 ? UiUtil.WARN : UiUtil.BAD);
            mos.set(Double.isNaN(s.mos) ? "-" : String.format("%.2f", s.mos), s.grade() + "（滿分 4.5）",
                    Double.isNaN(s.mos) ? null : s.mos >= 4 ? UiUtil.GOOD : s.mos >= 3.6 ? UiUtil.WARN : UiUtil.BAD);
        }
        long[] td = ctx.usage.today(), mo = ctx.usage.thisMonth();
        today.set(Util.formatBytes(td[0] + td[1]), "↓ " + Util.formatBytes(td[0]) + "　↑ " + Util.formatBytes(td[1]), null);
        month.set(Util.formatBytes(mo[0] + mo[1]), "↓ " + Util.formatBytes(mo[0]) + "　↑ " + Util.formatBytes(mo[1]), null);
        int est = 0; java.util.Set<String> hosts = new java.util.HashSet<>();
        for (ConnectionScanner.Conn c : ctx.connections) {
            if (c.state.equals("ESTABLISHED")) est++;
            if (c.hasRemote() && !c.remoteIp.startsWith("127.")) hosts.add(c.remoteIp);
        }
        conns.set(est + " 條", "連到 " + hosts.size() + " 台主機，歷史共 " + ctx.hosts.size() + " 台", null);
        GeoService.GeoInfo p = ctx.publicInfo;
        if (p != null) pub.set(p.ip, (p.isp == null ? "" : p.isp) + (p.city == null || p.city.isEmpty() ? "" : "，" + p.city), null);
        else pub.set("-", Settings.geoOnline() ? "查詢中…" : "線上查詢已關閉", null);

        PingTarget g = null;
        for (PingTarget x : ctx.targets) if (x.host.equals("閘道")) g = x;
        if (g != null) {
            PingTarget.Stats gs = g.stats();
            if (g.resolved.isEmpty()) gw.set("-", "找不到預設閘道", null);
            else gw.set(Util.formatMs(gs.avg), g.resolved + "　抖動 " + Util.formatMs(gs.jitter) + "　遺失 " + String.format("%.0f%%", gs.lossPct),
                    Double.isNaN(gs.avg) ? null : gs.avg < 5 && gs.lossPct == 0 ? UiUtil.GOOD : gs.avg < 15 && gs.lossPct < 2 ? UiUtil.WARN : UiUtil.BAD);
        } else gw.set("-", "未監測閘道（可在「網路品質」加入）", null);
        link.set(linkText, linkSub, null);

        // 白話判斷
        if (s != null && s.sent >= 5) {
            String v; Color c;
            if (Double.isNaN(s.avg)) { v = "目前無法連上網際網路"; c = UiUtil.BAD; }
            else if (s.avg < 60 && s.jitter < 15 && s.lossPct < 1) { v = "網路狀況良好，適合打遊戲、視訊通話。"; c = Theme.TEXT; }
            else if (s.avg < 120 && s.jitter < 30 && s.lossPct < 3) { v = "網路尚可，競技遊戲可能偶爾感到延遲。"; c = Theme.TEXT; }
            else { v = "網路不太穩定，建議執行「卡頓診斷」。"; c = UiUtil.BAD; }
            verdict.setText(v);
            verdict.setForeground(c);
            double use = (ctx.rateRx + ctx.rateTx) * 8 / 1e6;
            verdictSub.setText(String.format("<html>目前使用 %.2f Mbps 的流量。提醒：<b>延遲（ping）和網速（頻寬）是兩回事</b>——遊戲卡通常是延遲、抖動或封包遺失造成的，升級網速方案不一定有用。</html>", use));
        } else {
            verdict.setText("正在收集資料…");
            verdict.setForeground(Theme.TEXT);
            verdictSub.setText(" ");
        }

        if (tick % 5 == 1) rebuildLatSeries();
        trafficChart.repaint();
        latChart.repaint();
    }

    private int lastTargetCount = -1;

    private void rebuildLatSeries() {
        if (ctx.targets.size() == lastTargetCount) return;
        lastTargetCount = ctx.targets.size();
        latChart.clearSeries();
        int i = 0;
        for (PingTarget t : ctx.targets) latChart.addSeries(t.host, Charts.PALETTE[(i++ + 2) % Charts.PALETTE.length], t.history, false);
    }
}

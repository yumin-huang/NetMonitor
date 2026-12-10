package netmon.ui;

import netmon.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.*;
import java.util.List;

/** 即時流量：各網卡的上傳/下載速度與累計量。 */
public class TrafficPanel extends RefreshPanel {
    private final AppContext ctx = AppContext.get();
    private final JComboBox<String> ifaceBox = new JComboBox<>(new String[]{"全部（實體網卡合計）"});
    private final JComboBox<String> spanBox = new JComboBox<>(new String[]{"1 分鐘", "5 分鐘", "10 分鐘", "30 分鐘", "60 分鐘"});
    private final Charts.LineChart chart = new Charts.LineChart("即時流量", 60, v -> Util.formatRate(v));
    private final UiUtil.RowModel model = new UiUtil.RowModel(
            new String[]{"網卡", "下載速度", "上傳速度", "累計接收", "累計傳送", "計入總量", "類型", "連結速度", "錯誤 / 丟棄"},
            new Class<?>[]{String.class, Double.class, Double.class, Double.class, Double.class, String.class, String.class, String.class, String.class});
    private final JTable table = UiUtil.table(model);
    private final JLabel stats = new JLabel(" ");
    private String current = "";

    public TrafficPanel() {
        super(new BorderLayout(0, 12));
        setBorder(new EmptyBorder(22, 26, 22, 26));
        chart.setBinaryScale(true);
        chart.setPreferredSize(new Dimension(600, 320));
        ifaceBox.addActionListener(e -> rebind());
        spanBox.addActionListener(e -> chart.setVisiblePoints(new int[]{60, 300, 600, 1800, 3600}[spanBox.getSelectedIndex()]));
        JPanel top = UiUtil.flow(new JLabel("網卡："), ifaceBox, new JLabel("　時間範圍："), spanBox, UiUtil.help(Glossary.THROUGHPUT));
        JPanel north = new JPanel(new BorderLayout());
        north.setOpaque(false);
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(UiUtil.header("即時流量", "這台電腦現在正在上傳、下載多少資料。注意：這是「使用量」，不是你的網速上限。"), BorderLayout.NORTH);
        head.add(top, BorderLayout.SOUTH);
        north.add(head, BorderLayout.NORTH);
        stats.setBorder(new EmptyBorder(4, 8, 4, 8));
        stats.setForeground(Theme.TEXT2);
        north.add(stats, BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);

        UiUtil.setRenderer(table, 1, new UiUtil.BytesRenderer(true));
        UiUtil.setRenderer(table, 2, new UiUtil.BytesRenderer(true));
        UiUtil.setRenderer(table, 3, new UiUtil.BytesRenderer(false));
        UiUtil.setRenderer(table, 4, new UiUtil.BytesRenderer(false));
        UiUtil.widths(table, 220, 110, 110, 110, 110, 70, 140, 100, 140);
        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, chart, UiUtil.titled("網路介面", new JScrollPane(table)));
        sp.setOpaque(false);
        sp.setResizeWeight(0.6);
        add(sp, BorderLayout.CENTER);
        rebind();
    }

    private void rebind() {
        String sel = (String) ifaceBox.getSelectedItem();
        if (sel == null || sel.equals(current)) return;
        current = sel;
        chart.clearSeries();
        if (ifaceBox.getSelectedIndex() <= 0) {
            chart.addSeries("下載", Charts.DOWN, ctx.totalRx, true);
            chart.addSeries("上傳", Charts.UP, ctx.totalTx, true);
        } else {
            RingBuffer[] h = ctx.ifaceHistory.get(sel);
            if (h != null) { chart.addSeries("下載", Charts.DOWN, h[0], true); chart.addSeries("上傳", Charts.UP, h[1], true); }
        }
        chart.repaint();
    }

    @Override
    public void refresh() {
        Map<String, double[]> rates = ctx.ifaceRates;
        // 更新下拉選單
        Set<String> existing = new HashSet<>();
        for (int i = 1; i < ifaceBox.getItemCount(); i++) existing.add(ifaceBox.getItemAt(i));
        for (String n : rates.keySet()) if (!existing.contains(n)) ifaceBox.addItem(n);

        Map<String, netmon.win.WinNative.IfStat> win = new HashMap<>();
        if (ctx.traffic.lastWinStats != null) for (netmon.win.WinNative.IfStat s : ctx.traffic.lastWinStats) win.put(s.alias, s);
        List<Object[]> rows = new ArrayList<>();
        for (Map.Entry<String, double[]> e : rates.entrySet()) {
            double[] v = e.getValue();
            netmon.win.WinNative.IfStat s = win.get(e.getKey());
            rows.add(new Object[]{e.getKey(), v[0], v[1], v[2], v[3], v[4] == 1 ? "是" : "否",
                    s == null ? "" : s.typeName(), s == null || s.speedRx <= 0 ? "" : Util.formatBits(s.speedRx / 8.0),
                    s == null ? "" : (s.rxErrors + s.txErrors) + " / " + (s.rxDiscards + s.txDiscards)});
        }
        UiUtil.update(table, model, rows, 0);

        long dur = System.currentTimeMillis() - ctx.sessionStart;
        double sec = Math.max(1, dur / 1000.0);
        stats.setText(String.format("<html>本次監測 %s　｜　累計 <b>↓ %s　↑ %s</b>　｜　平均 ↓ %s　↑ %s　｜　峰值 ↓ %s　↑ %s</html>",
                Util.formatDuration(dur), Util.formatBytes(ctx.sessionRx), Util.formatBytes(ctx.sessionTx),
                Util.formatRate(ctx.sessionRx / sec), Util.formatRate(ctx.sessionTx / sec),
                Util.formatRate(ctx.peakRx), Util.formatRate(ctx.peakTx)));
        if (chart.seriesCount() == 0) { current = ""; rebind(); }
        chart.repaint();
    }
}

package netmon.ui;

import netmon.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.*;
import java.util.List;

/** 網路品質：持續測量多個目標的延遲、抖動、封包遺失，並記錄異常事件。 */
public class QualityPanel extends RefreshPanel {
    private final AppContext ctx = AppContext.get();
    private final JTextField hostField = new JTextField(16);
    private final UiUtil.RowModel model = new UiUtil.RowModel(
            new String[]{"目標", "實際位址", "目前", "最低", "平均", "最高", "抖動", "標準差", "遺失率", "總送出 / 遺失", "MOS", "評等"},
            new Class<?>[]{String.class, String.class, Double.class, Double.class, Double.class, Double.class, Double.class, Double.class, Double.class, String.class, Double.class, String.class});
    private final JTable table = UiUtil.table(model);
    private final UiUtil.RowModel evModel = new UiUtil.RowModel(new String[]{"時間", "類型", "目標", "內容"},
            new Class<?>[]{Long.class, String.class, String.class, String.class});
    private final JTable evTable = UiUtil.table(evModel);
    private final Charts.LineChart chart = new Charts.LineChart("延遲走勢（紅色刻度 = 封包遺失）", 300, v -> String.format("%.0f ms", v));
    private final JComboBox<String> span = new JComboBox<>(new String[]{"1 分鐘", "5 分鐘", "10 分鐘"});
    private int lastCount = -1, lastEvents = -1;
    private String chartSel = null;

    public QualityPanel() {
        super(new BorderLayout(0, 12));
        setBorder(new EmptyBorder(22, 26, 22, 26));
        JPanel north = new JPanel(new BorderLayout());
        north.setOpaque(false);
        north.add(UiUtil.header("網路品質", "持續測量延遲、抖動與封包遺失——這些才是影響遊戲與視訊的關鍵，而不是網速。"), BorderLayout.NORTH);
        hostField.putClientProperty("JTextField.placeholderText", "輸入 IP 或網址，例如 google.com");
        JButton add = UiUtil.button("加入監測", e -> addTarget());
        hostField.addActionListener(e -> addTarget());
        JButton remove = UiUtil.button("移除選取", e -> {
            int r = table.getSelectedRow();
            if (r < 0) return;
            String h = (String) model.getValueAt(table.convertRowIndexToModel(r), 0);
            for (PingTarget t : ctx.targets) if (t.host.equals(h)) ctx.removeTarget(t);
            ctx.saveTargets();
            refresh();
        });
        JButton mtr = UiUtil.button("路由追蹤", e -> {
            int r = table.getSelectedRow();
            if (r >= 0) MainFrame.get().openMtr((String) model.getValueAt(table.convertRowIndexToModel(r), 1));
        });
        span.setSelectedIndex(1);
        span.addActionListener(e -> chart.setVisiblePoints(new int[]{60, 300, 600}[span.getSelectedIndex()]));
        north.add(UiUtil.flow(hostField, add, remove, mtr, new JLabel("　圖表範圍"), span,
                UiUtil.help(Glossary.LATENCY), UiUtil.help(Glossary.JITTER), UiUtil.help(Glossary.LOSS), UiUtil.help(Glossary.MOS)), BorderLayout.CENTER);
        add(north, BorderLayout.NORTH);

        for (int c : new int[]{2, 3, 4, 5}) UiUtil.setRenderer(table, c, new UiUtil.MsRenderer(60, 120));
        UiUtil.setRenderer(table, 6, new UiUtil.MsRenderer(15, 30));
        UiUtil.setRenderer(table, 7, new UiUtil.MsRenderer(15, 30));
        UiUtil.setRenderer(table, 8, new UiUtil.PctRenderer(0.5, 2));
        UiUtil.widths(table, 130, 120, 80, 80, 80, 80, 80, 80, 80, 110, 60, 60);
        UiUtil.setRenderer(evTable, 0, new UiUtil.TimeRenderer());
        UiUtil.widths(evTable, 150, 60, 150, 400);
        table.getSelectionModel().addListSelectionListener(e -> {
            int r = table.getSelectedRow();
            chartSel = r < 0 ? null : (String) model.getValueAt(table.convertRowIndexToModel(r), 0);
            lastCount = -1;
        });

        JPanel top = UiUtil.titled("監測目標（點選一列可只看該目標的圖表）", new JScrollPane(table));
        top.setPreferredSize(new Dimension(800, 200));
        JSplitPane bottom = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, chart, UiUtil.titled("事件紀錄（超過設定門檻時記錄）", new JScrollPane(evTable)));
        bottom.setResizeWeight(0.62);
        bottom.setOpaque(false);
        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, bottom);
        sp.setResizeWeight(0.35);
        add(sp, BorderLayout.CENTER);
    }

    private void addTarget() {
        String h = hostField.getText().trim();
        if (h.isEmpty()) return;
        ctx.addTarget(h);
        ctx.saveTargets();
        hostField.setText("");
        refresh();
    }

    @Override
    public void refresh() {
        List<Object[]> rows = new ArrayList<>();
        for (PingTarget t : ctx.targets) {
            PingTarget.Stats s = t.stats();
            rows.add(new Object[]{t.host, t.resolved.isEmpty() ? (t.host.equals("閘道") ? "（找不到）" : t.host) : t.resolved,
                    t.last, s.min, s.avg, s.max, s.jitter, s.stddev, s.lossPct,
                    s.sentTotal + " / " + s.lostTotal, Double.isNaN(s.mos) ? Double.NaN : Math.round(s.mos * 100) / 100.0, s.grade()});
        }
        UiUtil.update(table, model, rows, 0);

        int key = ctx.targets.size() * 31 + (chartSel == null ? 0 : chartSel.hashCode());
        if (key != lastCount) {
            lastCount = key;
            chart.clearSeries();
            int i = 0;
            for (PingTarget t : ctx.targets) {
                Color c = Charts.PALETTE[i++ % Charts.PALETTE.length];
                if (chartSel == null || chartSel.equals(t.host)) chart.addSeries(t.host, c, t.history, chartSel != null);
            }
        }
        chart.repaint();

        if (ctx.events.size() != lastEvents) {
            lastEvents = ctx.events.size();
            List<Object[]> ev = new ArrayList<>();
            for (AppContext.Event e : ctx.events) ev.add(new Object[]{e.time, e.level, e.source, e.message});
            Collections.reverse(ev);
            evModel.setRows(ev);
        }
    }
}

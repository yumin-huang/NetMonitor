package netmon.ui;

import netmon.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.*;
import java.util.List;

/** 用量統計：每小時 / 每日 / 每月的上傳下載量（關閉程式也會保留）。 */
public class UsagePanel extends RefreshPanel {
    private final AppContext ctx = AppContext.get();
    private final JComboBox<String> mode = new JComboBox<>(new String[]{"每小時（最近 48 小時）", "每日（最近 31 天）", "每月（最近 12 個月）", "每年"});
    private final Charts.BarChart chart = new Charts.BarChart("用量");
    private final UiUtil.RowModel model = new UiUtil.RowModel(new String[]{"時段", "下載", "上傳", "合計"},
            new Class<?>[]{String.class, Double.class, Double.class, Double.class});
    private final JTable table = UiUtil.table(model);
    private final JLabel summary = new JLabel(" ");
    private int tick;

    public UsagePanel() {
        super(new BorderLayout(0, 12));
        setBorder(new EmptyBorder(22, 26, 22, 26));
        mode.addActionListener(e -> reload());
        JButton export = UiUtil.button("匯出 CSV", e -> UiUtil.exportCsv(this, table, "網路用量"));
        JButton clear = UiUtil.button("清除所有紀錄", e -> {
            if (JOptionPane.showConfirmDialog(this, "確定要清除所有用量紀錄嗎？此動作無法復原。", "確認", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                ctx.usage.clear(); reload();
            }
        });
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(UiUtil.header("用量統計", "每小時、每日、每月用了多少流量。資料只存在你的電腦裡。"), BorderLayout.NORTH);
        top.add(head, BorderLayout.CENTER);
        head.add(UiUtil.flow(new JLabel("檢視："), mode, export, clear,
                UiUtil.muted("（關閉程式期間的流量不會被記錄）")), BorderLayout.SOUTH);
        summary.setBorder(new EmptyBorder(4, 8, 4, 8));
        top.add(summary, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);
        for (int i = 1; i <= 3; i++) UiUtil.setRenderer(table, i, new UiUtil.BytesRenderer(false));
        chart.setPreferredSize(new Dimension(600, 300));
        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, chart, UiUtil.card(table));
        sp.setResizeWeight(0.55);
        add(sp, BorderLayout.CENTER);
        reload();
    }

    private void reload() {
        int idx = mode.getSelectedIndex();
        int keyLen = new int[]{13, 10, 7, 4}[idx];
        int n = new int[]{48, 31, 12, 20}[idx];
        LinkedHashMap<String, long[]> data = ctx.usage.aggregate(keyLen, n);
        String[] labels = new String[data.size()];
        double[][] vals = new double[data.size()][];
        List<Object[]> rows = new ArrayList<>();
        int i = 0;
        for (Map.Entry<String, long[]> e : data.entrySet()) {
            String k = e.getKey();
            labels[i] = keyLen == 13 ? k.substring(11) + "時" : keyLen == 10 ? k.substring(5) : k;
            vals[i] = new double[]{e.getValue()[0], e.getValue()[1]};
            rows.add(new Object[]{keyLen == 13 ? k + ":00" : k, (double) e.getValue()[0], (double) e.getValue()[1], (double) (e.getValue()[0] + e.getValue()[1])});
            i++;
        }
        chart.setData(labels, vals);
        Collections.reverse(rows);
        model.setRows(rows);
        long[] td = ctx.usage.today(), mo = ctx.usage.thisMonth(), all = ctx.usage.sumSince("");
        summary.setText(String.format("<html>今日 <b>↓ %s ↑ %s</b>　｜　本月 <b>↓ %s ↑ %s</b>　｜　全部紀錄 ↓ %s ↑ %s</html>",
                Util.formatBytes(td[0]), Util.formatBytes(td[1]), Util.formatBytes(mo[0]), Util.formatBytes(mo[1]),
                Util.formatBytes(all[0]), Util.formatBytes(all[1])));
    }

    @Override public void refresh() { if (++tick % 10 == 0) reload(); }
    @Override public void onShow() { reload(); }
}

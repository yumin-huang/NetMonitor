package netmon.ui;

import netmon.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.*;
import java.util.List;

/** MTR 連續路由追蹤元件：顯示每一跳的延遲與遺失，並自動判讀問題發生在哪一跳。 */
public class MtrView extends JPanel {
    private final JTextField host = new JTextField(18);
    private final JButton startBtn = new JButton("開始追蹤");
    private final UiUtil.RowModel model = new UiUtil.RowModel(
            new String[]{"跳", "IP 位址", "主機名稱", "位置", "ISP / 組織", "遺失率", "送出", "最近", "平均", "最佳", "最差", "抖動", "判讀"},
            new Class<?>[]{Integer.class, String.class, String.class, String.class, String.class, Double.class, Integer.class,
                    Double.class, Double.class, Double.class, Double.class, Double.class, String.class});
    private final JTable table = UiUtil.table(model);
    private final JLabel verdict = new JLabel(" ");
    private Mtr mtr;

    public MtrView(boolean showInput) {
        super(new BorderLayout(0, 8));
        setOpaque(false);
        host.putClientProperty("JTextField.placeholderText", "IP 或網址");
        startBtn.addActionListener(e -> { if (mtr != null && mtr.isRunning()) stop(); else start(host.getText().trim()); });
        host.addActionListener(e -> start(host.getText().trim()));
        if (showInput) add(UiUtil.flow(new JLabel("目標："), host, startBtn, UiUtil.help(Glossary.MTR),
                UiUtil.muted(netmon.win.WinNative.available() ? "（精準模式：Windows ICMP API）" : "（相容模式：延遲為估計值）")), BorderLayout.NORTH);
        UiUtil.setRenderer(table, 5, new UiUtil.PctRenderer(1, 5));
        for (int c = 7; c <= 10; c++) UiUtil.setRenderer(table, c, new UiUtil.MsRenderer(80, 150));
        UiUtil.setRenderer(table, 11, new UiUtil.MsRenderer(15, 30));
        UiUtil.widths(table, 36, 130, 200, 160, 180, 70, 50, 70, 70, 70, 70, 70, 230);
        table.setComponentPopupMenu(popup());
        add(UiUtil.card(table), BorderLayout.CENTER);
        verdict.setBorder(new EmptyBorder(4, 4, 0, 4));
        add(verdict, BorderLayout.SOUTH);
    }

    private JPopupMenu popup() {
        JPopupMenu m = new JPopupMenu();
        JMenuItem c = new JMenuItem("複製全部結果");
        c.addActionListener(e -> {
            StringBuilder sb = new StringBuilder("MTR → " + (mtr == null ? "" : mtr.target) + "\n");
            for (Object[] r : model.rows()) {
                sb.append(String.format("%2s  %-16s %-40s 遺失 %5.1f%%  平均 %s  最差 %s%n", r[0], r[1], r[2], (Double) r[5],
                        Util.formatMs((Double) r[8]), Util.formatMs((Double) r[10])));
            }
            UiUtil.copy(sb.toString());
        });
        m.add(c);
        return m;
    }

    public void start(String target) {
        if (target == null || target.isEmpty()) return;
        stop();
        host.setText(target);
        mtr = new Mtr(target, 30);
        mtr.start();
        startBtn.setText("停止");
        verdict.setText("追蹤中…");
    }

    public void stop() {
        if (mtr != null) mtr.stop();
        startBtn.setText("開始追蹤");
    }

    public boolean isRunning() { return mtr != null && mtr.isRunning(); }
    public Mtr mtr() { return mtr; }

    public void refresh() {
        if (mtr == null) return;
        if (!mtr.error().isEmpty()) { verdict.setText(mtr.error()); stop(); return; }
        List<Mtr.Hop> hops = new ArrayList<>(mtr.hops());
        int dest = mtr.destinationTtl();
        if (dest > 0 && hops.size() > dest) hops = hops.subList(0, dest);
        // 去除結尾一連串完全無回應的跳（尚未到達時）
        int lastResp = -1;
        for (int i = 0; i < hops.size(); i++) if (hops.get(i).recv > 0) lastResp = i;
        if (dest < 0 && lastResp >= 0 && lastResp + 3 < hops.size()) hops = hops.subList(0, lastResp + 3);

        GeoService geo = GeoService.get();
        List<Object[]> rows = new ArrayList<>();
        String[] notes = analyze(hops, dest);
        for (int i = 0; i < hops.size(); i++) {
            Mtr.Hop h = hops.get(i);
            String ip = h.ip;
            GeoService.GeoInfo g = ip.isEmpty() ? null : geo.geo(ip);
            String hn = ip.isEmpty() ? "" : geo.hostname(ip);
            synchronized (h) {
                rows.add(new Object[]{h.ttl, ip.isEmpty() ? "* * *" : ip, hn == null ? "…" : hn,
                        g != null ? g.location() : (!ip.isEmpty() && Util.isPrivateOrLocal(ip) ? "區域網路" : ""), g != null ? g.owner() : "",
                        h.loss(), h.sent, h.last, h.avg(), h.best, h.worst, h.jitter(), notes[i]});
            }
        }
        UiUtil.update(table, model, rows, 0);
        verdict.setText("<html>" + summary(hops, dest) + "</html>");
    }

    /** 對每一跳產生判讀文字。 */
    private String[] analyze(List<Mtr.Hop> hops, int dest) {
        String[] n = new String[hops.size()];
        Arrays.fill(n, "");
        double prevAvg = 0;
        for (int i = 0; i < hops.size(); i++) {
            Mtr.Hop h = hops.get(i);
            double avg = h.avg();
            if (h.sent < 3) continue;
            if (h.recv == 0) { n[i] = "不回應（常見，可忽略）"; continue; }
            // 後面是否有比這跳更低的遺失？
            double laterMinLoss = 100;
            for (int j = i + 1; j < hops.size(); j++) if (hops.get(j).sent >= 3) laterMinLoss = Math.min(laterMinLoss, hops.get(j).loss());
            if (h.loss() >= 2) {
                if (i < hops.size() - 1 && laterMinLoss < h.loss() / 2) n[i] = "只有這站遺失 → 節點限制 ping，可忽略";
                else n[i] = "⚠ 從這裡開始遺失封包";
            }
            if (!Double.isNaN(avg) && prevAvg > 0 && avg - prevAvg >= 30) {
                boolean persists = true;
                for (int j = i + 1; j < hops.size(); j++) {
                    double a = hops.get(j).avg();
                    if (!Double.isNaN(a) && a < avg - 20) { persists = false; break; }
                }
                String jump = String.format("+%.0f ms", avg - prevAvg);
                n[i] = (n[i].isEmpty() ? "" : n[i] + "；") + (persists ? "⚠ 延遲在這裡增加 " + jump + "（可能是跨國 / 海纜）" : "延遲暫時升高 " + jump + "，後面恢復 → 可忽略");
            }
            if (i == 0 && !Double.isNaN(avg) && (avg > 10 || h.jitter() > 5)) n[i] = (n[i].isEmpty() ? "" : n[i] + "；") + "⚠ 家裡網路延遲偏高或不穩";
            if (!Double.isNaN(avg)) prevAvg = avg;
            if (i == hops.size() - 1 && dest > 0) n[i] = (n[i].isEmpty() ? "" : n[i] + "；") + "目的地";
        }
        return n;
    }

    private String summary(List<Mtr.Hop> hops, int dest) {
        if (hops.isEmpty()) return "追蹤中…";
        Mtr.Hop last = hops.get(hops.size() - 1);
        if (last.sent < 3) return "收集資料中…（每秒對每一跳送出 1 個探測）";
        StringBuilder sb = new StringBuilder();
        if (dest > 0) sb.append(String.format("<b>共 %d 跳到達目的地</b>，平均延遲 %s，遺失 %.1f%%。", dest, Util.formatMs(last.avg()), last.loss()));
        else sb.append("<b>目的地未回應</b>（可能阻擋 ping），以下為能測到的路段。");
        Mtr.Hop first = hops.get(0);
        if (first.recv > 0 && (first.avg() > 10 || first.loss() > 1)) sb.append("　第 1 跳（你家路由器）就不穩定：問題在家裡的網路。");
        return sb.toString();
    }
}

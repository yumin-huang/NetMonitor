package netmon.ui;

import netmon.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.*;
import java.util.List;

/** 程式流量：每個程式用了多少流量、連到哪些主機（需要 Npcap）。 */
public class ProcessPanel extends RefreshPanel {
    private final AppContext ctx = AppContext.get();
    private final JLabel status = new JLabel(" ");
    private final JButton startBtn = UiUtil.button("啟動封包擷取", e -> ctx.runAsync(ctx.capture::start));
    private final JCheckBox group = new JCheckBox("依程式名稱合併", true);
    private final UiUtil.RowModel model = new UiUtil.RowModel(
            new String[]{"程式", "PID", "下載速度", "上傳速度", "封包/秒", "累計下載", "累計上傳", "連線數", "遠端主機", "路徑"},
            new Class<?>[]{String.class, String.class, Double.class, Double.class, Long.class, Double.class, Double.class, Integer.class, Integer.class, String.class});
    private final JTable table = UiUtil.table(model);
    private final UiUtil.RowModel epModel = new UiUtil.RowModel(
            new String[]{"遠端位址", "主機名稱", "協定", "服務", "位置", "ISP / 組織", "下載速度", "上傳速度", "累計下載", "累計上傳", "最後活動"},
            new Class<?>[]{String.class, String.class, String.class, String.class, String.class, String.class, Double.class, Double.class, Double.class, Double.class, Long.class});
    private final JTable epTable = UiUtil.table(epModel);
    private final Charts.LineChart chart = new Charts.LineChart("選取程式的流量", 120, v -> Util.formatRate(v));
    private final Map<String, RingBuffer[]> history = new HashMap<>();
    private String selectedKey = null;

    public ProcessPanel() {
        super(new BorderLayout(0, 12));
        setBorder(new EmptyBorder(22, 26, 22, 26));
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(UiUtil.header("程式流量", "哪個程式在用網路？各用了多少、連到哪裡。"), BorderLayout.NORTH);
        head.add(UiUtil.flow(status, startBtn, UiUtil.link("下載 Npcap（免費）", "https://npcap.com/#download"), UiUtil.help(Glossary.CAPTURE)), BorderLayout.SOUTH);
        top.add(head, BorderLayout.NORTH);
        top.add(UiUtil.flow(group, UiUtil.muted("點選上方程式，下方會顯示它連到哪些主機、各用多少流量")), BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);

        for (int c : new int[]{2, 3}) UiUtil.setRenderer(table, c, new UiUtil.BytesRenderer(true));
        for (int c : new int[]{5, 6}) UiUtil.setRenderer(table, c, new UiUtil.BytesRenderer(false));
        UiUtil.widths(table, 180, 70, 100, 100, 70, 100, 100, 60, 70, 300);
        for (int c : new int[]{6, 7}) UiUtil.setRenderer(epTable, c, new UiUtil.BytesRenderer(true));
        for (int c : new int[]{8, 9}) UiUtil.setRenderer(epTable, c, new UiUtil.BytesRenderer(false));
        UiUtil.setRenderer(epTable, 10, new UiUtil.TimeRenderer());
        UiUtil.widths(epTable, 170, 200, 50, 90, 180, 200, 90, 90, 90, 90, 140);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            int r = table.getSelectedRow();
            String k = r < 0 ? null : (String) model.getValueAt(table.convertRowIndexToModel(r), 0);
            if (!Objects.equals(k, selectedKey)) { selectedKey = k; rebindChart(); refreshEndpoints(); }
        });
        group.setOpaque(false);
        group.addActionListener(e -> { history.clear(); refresh(); });
        chart.setBinaryScale(true);
        JSplitPane bottom = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, chart, UiUtil.titled("此程式的遠端主機", new JScrollPane(epTable)));
        bottom.setResizeWeight(0.35);
        JSplitPane sp = new JSplitPane(JSplitPane.VERTICAL_SPLIT, UiUtil.card(table), bottom);
        sp.setResizeWeight(0.55);
        add(sp, BorderLayout.CENTER);
    }

    private String keyFor(int pid) {
        String name = pid < 0 ? "（系統 / 無法辨識）" : ctx.processName(pid);
        if (name.isEmpty()) name = "PID " + pid;
        return group.isSelected() ? name : name + " [" + pid + "]";
    }

    private void rebindChart() {
        chart.clearSeries();
        RingBuffer[] h = selectedKey == null ? null : history.get(selectedKey);
        if (h != null) { chart.addSeries("下載", Charts.DOWN, h[0], true); chart.addSeries("上傳", Charts.UP, h[1], true); }
        chart.repaint();
    }

    @Override
    public void refresh() {
        PacketCapture cap = ctx.capture;
        boolean on = cap.isRunning();
        status.setText("<html><b>封包擷取：</b>" + UiUtil.esc(cap.message()) + "</html>");
        status.setForeground(on ? UiUtil.GOOD : cap.state() == PacketCapture.State.STOPPED ? Theme.TEXT : UiUtil.WARN);
        startBtn.setVisible(!on);

        // 依 PID 統計連線
        Map<String, Set<String>> remotes = new HashMap<>();
        Map<String, int[]> connCount = new HashMap<>();
        Map<String, Set<Integer>> pids = new LinkedHashMap<>();
        for (ConnectionScanner.Conn c : ctx.connections) {
            if (c.pid <= 0) continue;
            String k = keyFor(c.pid);
            pids.computeIfAbsent(k, x -> new TreeSet<>()).add(c.pid);
            if (c.hasRemote()) {
                connCount.computeIfAbsent(k, x -> new int[1])[0]++;
                remotes.computeIfAbsent(k, x -> new HashSet<>()).add(c.remoteIp);
            }
        }
        Map<String, double[]> agg = new LinkedHashMap<>(); // rateRx, rateTx, pk, totRx, totTx
        if (on) {
            for (Map.Entry<Integer, PacketCapture.Counter> e : cap.byPid.entrySet()) {
                String k = keyFor(e.getKey());
                PacketCapture.Counter c = e.getValue();
                double[] a = agg.computeIfAbsent(k, x -> new double[5]);
                a[0] += c.rateRx; a[1] += c.rateTx; a[2] += c.ratePk; a[3] += c.rx.sum(); a[4] += c.tx.sum();
                pids.computeIfAbsent(k, x -> new TreeSet<>()).add(e.getKey());
            }
            for (PacketCapture.Endpoint ep : cap.byEndpoint.values())
                remotes.computeIfAbsent(keyFor(ep.pid), x -> new HashSet<>()).add(ep.ip);
        }
        List<Object[]> rows = new ArrayList<>();
        for (Map.Entry<String, Set<Integer>> e : pids.entrySet()) {
            String k = e.getKey();
            double[] a = agg.getOrDefault(k, new double[5]);
            int firstPid = e.getValue().iterator().next();
            String pidStr = e.getValue().size() == 1 ? String.valueOf(firstPid) : e.getValue().size() + " 個";
            String path = Util.isWindows() && firstPid > 0 ? netmon.win.WinNative.processPath(firstPid) : "";
            rows.add(new Object[]{k, pidStr, a[0], a[1], (long) a[2], a[3], a[4],
                    connCount.getOrDefault(k, new int[1])[0], remotes.getOrDefault(k, Collections.emptySet()).size(), path});
            RingBuffer[] h = history.computeIfAbsent(k, x -> new RingBuffer[]{new RingBuffer(600), new RingBuffer(600)});
            h[0].add(a[0]); h[1].add(a[1]);
        }
        rows.sort((x, y) -> Double.compare((Double) y[2] + (Double) y[3], (Double) x[2] + (Double) x[3]));
        UiUtil.update(table, model, rows, 0);
        if (selectedKey != null && chart.seriesCount() == 0) rebindChart();
        chart.repaint();
        refreshEndpoints();
    }

    private void refreshEndpoints() {
        List<Object[]> rows = new ArrayList<>();
        if (selectedKey != null) {
            GeoService geo = ctx.geo;
            if (ctx.capture.isRunning()) {
                for (PacketCapture.Endpoint ep : ctx.capture.byEndpoint.values()) {
                    if (!keyFor(ep.pid).equals(selectedKey)) continue;
                    GeoService.GeoInfo g = geo.geo(ep.ip);
                    String h = geo.hostname(ep.ip);
                    rows.add(new Object[]{ConnectionScanner.Conn.addr(ep.ip, ep.port), h == null ? "…" : h, ep.proto, HostRecord.serviceName(ep.port),
                            g == null ? (Util.isPrivateOrLocal(ep.ip) ? "區域網路" : "") : g.location(), g == null ? "" : g.owner(),
                            (double) ep.rateRx, (double) ep.rateTx, (double) ep.rx.sum(), (double) ep.tx.sum(), ep.lastSeen});
                }
            } else {
                for (ConnectionScanner.Conn c : ctx.connections) {
                    if (c.pid <= 0 || !c.hasRemote() || !keyFor(c.pid).equals(selectedKey)) continue;
                    GeoService.GeoInfo g = geo.geo(c.remoteIp);
                    String h = geo.hostname(c.remoteIp);
                    rows.add(new Object[]{ConnectionScanner.Conn.addr(c.remoteIp, c.remotePort), h == null ? "…" : h, c.proto, HostRecord.serviceName(c.remotePort),
                            g == null ? (Util.isPrivateOrLocal(c.remoteIp) ? "區域網路" : "") : g.location(), g == null ? "" : g.owner(),
                            0.0, 0.0, 0.0, 0.0, System.currentTimeMillis()});
                }
            }
        }
        rows.sort((x, y) -> Double.compare((Double) y[8] + (Double) y[9], (Double) x[8] + (Double) x[9]));
        UiUtil.update(epTable, epModel, rows, 0);
    }
}

package netmon.ui;

import netmon.*;
import netmon.ConnectionScanner.Conn;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.util.*;
import java.util.List;

/** 連線與主機：目前所有連線，以及曾經連過的主機（是誰、在哪裡）。 */
public class ConnectionsPanel extends RefreshPanel {
    private final AppContext ctx = AppContext.get();
    private final JTextField filter = new JTextField(18);
    private final JCheckBox hideListen = new JCheckBox("隱藏等待中 / 本機", true);
    private final JCheckBox onlyEst = new JCheckBox("只顯示已建立的連線", false);
    private final JCheckBox hidePrivate = new JCheckBox("隱藏區域網路", false);

    private final UiUtil.RowModel live = new UiUtil.RowModel(
            new String[]{"協定", "遠端位址", "主機名稱", "國家 / 地區", "城市", "ISP / 組織", "狀態", "服務", "程式", "PID", "本機位址", "下載速度", "上傳速度"},
            new Class<?>[]{String.class, String.class, String.class, String.class, String.class, String.class, String.class, String.class, String.class, Integer.class, String.class, Double.class, Double.class});
    private final JTable liveTable = UiUtil.table(live);

    private final UiUtil.RowModel hist = new UiUtil.RowModel(
            new String[]{"IP 位址", "主機名稱", "國家", "地區 / 城市", "ISP / 組織", "AS 編號", "首次連線", "最後連線", "連線次數", "連接埠", "程式", "本次下載", "本次上傳", "狀態"},
            new Class<?>[]{String.class, String.class, String.class, String.class, String.class, String.class, Long.class, Long.class, Integer.class, String.class, String.class, Double.class, Double.class, String.class});
    private final JTable histTable = UiUtil.table(hist);
    private final JLabel summary = UiUtil.muted(" ");
    private final JTabbedPane tabs = new JTabbedPane();
    private int tick;

    public ConnectionsPanel() {
        super(new BorderLayout(0, 12));
        setBorder(new EmptyBorder(22, 26, 22, 26));
        JPanel north = new JPanel(new BorderLayout());
        north.setOpaque(false);
        north.add(UiUtil.header("連線與主機", "你的電腦正在跟誰連線？對方是誰、在哪個國家、屬於哪家公司。"), BorderLayout.NORTH);
        filter.putClientProperty("JTextField.placeholderText", "搜尋 IP、主機、程式、國家…");
        filter.putClientProperty("JTextField.showClearButton", true);
        filter.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { refresh(); }
            public void removeUpdate(DocumentEvent e) { refresh(); }
            public void changedUpdate(DocumentEvent e) { refresh(); }
        });
        for (JCheckBox c : new JCheckBox[]{hideListen, onlyEst, hidePrivate}) { c.setOpaque(false); c.addActionListener(e -> refresh()); }
        JButton export = UiUtil.button("匯出 CSV", e -> UiUtil.exportCsv(this, tabs.getSelectedIndex() == 0 ? liveTable : histTable,
                tabs.getSelectedIndex() == 0 ? "目前連線" : "主機歷史"));
        JButton clear = UiUtil.button("清除歷史", e -> {
            if (JOptionPane.showConfirmDialog(this, "確定清除所有主機歷史紀錄？", "確認", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) ctx.clearHosts();
        });
        north.add(UiUtil.flow(filter, hideListen, onlyEst, hidePrivate, export, clear, UiUtil.help(Glossary.GEO)), BorderLayout.CENTER);
        north.add(summary, BorderLayout.SOUTH);
        add(north, BorderLayout.NORTH);

        UiUtil.widths(liveTable, 50, 190, 220, 110, 110, 200, 100, 100, 130, 60, 170, 90, 90);
        UiUtil.setRenderer(liveTable, 11, new UiUtil.BytesRenderer(true));
        UiUtil.setRenderer(liveTable, 12, new UiUtil.BytesRenderer(true));
        UiUtil.widths(histTable, 140, 220, 100, 150, 200, 180, 140, 140, 70, 120, 160, 90, 90, 70);
        UiUtil.setRenderer(histTable, 6, new UiUtil.TimeRenderer());
        UiUtil.setRenderer(histTable, 7, new UiUtil.TimeRenderer());
        UiUtil.setRenderer(histTable, 11, new UiUtil.BytesRenderer(false));
        UiUtil.setRenderer(histTable, 12, new UiUtil.BytesRenderer(false));
        liveTable.setComponentPopupMenu(menu(liveTable, 1, true));
        histTable.setComponentPopupMenu(menu(histTable, 0, false));

        tabs.addTab("目前連線", UiUtil.card(liveTable));
        tabs.addTab("主機歷史", UiUtil.card(histTable));
        tabs.addChangeListener(e -> refresh());
        add(tabs, BorderLayout.CENTER);
    }

    private JPopupMenu menu(JTable t, int ipCol, boolean hasPort) {
        JPopupMenu m = new JPopupMenu();
        java.util.function.Supplier<String> ip = () -> {
            int r = t.getSelectedRow();
            if (r < 0) return null;
            String v = String.valueOf(t.getModel().getValueAt(t.convertRowIndexToModel(r), ipCol));
            if (hasPort) {
                if (v.startsWith("[")) v = v.substring(1, v.indexOf(']'));
                else if (v.lastIndexOf(':') > 0 && v.indexOf(':') == v.lastIndexOf(':')) v = v.substring(0, v.lastIndexOf(':'));
            }
            return v;
        };
        JMenuItem copy = new JMenuItem("複製 IP 位址");
        copy.addActionListener(e -> { String s = ip.get(); if (s != null) UiUtil.copy(s); });
        JMenuItem row = new JMenuItem("複製整列");
        row.addActionListener(e -> UiUtil.copyRows(t));
        JMenuItem ping = new JMenuItem("持續監測延遲（加入網路品質）");
        ping.addActionListener(e -> { String s = ip.get(); if (s != null) { ctx.addTarget(s); ctx.saveTargets(); MainFrame.get().show("quality"); } });
        JMenuItem mtr = new JMenuItem("路由追蹤 (MTR)");
        mtr.addActionListener(e -> { String s = ip.get(); if (s != null) MainFrame.get().openMtr(s); });
        JMenuItem map = new JMenuItem("在地圖上查看");
        map.addActionListener(e -> {
            String s = ip.get();
            GeoService.GeoInfo g = s == null ? null : ctx.geo.geo(s);
            if (g != null && !Double.isNaN(g.lat)) UiUtil.openUrl("https://www.openstreetmap.org/?mlat=" + g.lat + "&mlon=" + g.lon + "#map=8/" + g.lat + "/" + g.lon);
            else JOptionPane.showMessageDialog(this, "此 IP 沒有位置資料。");
        });
        JMenuItem whois = new JMenuItem("查詢 IP 擁有者（bgp.he.net）");
        whois.addActionListener(e -> { String s = ip.get(); if (s != null) UiUtil.openUrl("https://bgp.he.net/ip/" + s); });
        m.add(copy); m.add(row); m.addSeparator(); m.add(ping); m.add(mtr); m.addSeparator(); m.add(map); m.add(whois);
        return m;
    }

    private boolean match(String q, Object... vals) {
        if (q.isEmpty()) return true;
        for (Object v : vals) if (v != null && v.toString().toLowerCase(Locale.ROOT).contains(q)) return true;
        return false;
    }

    @Override
    public void refresh() {
        tick++;
        String q = filter.getText().trim().toLowerCase(Locale.ROOT);
        GeoService geo = ctx.geo;
        boolean cap = ctx.capture.isRunning();
        if (tabs.getSelectedIndex() == 0) {
            List<Object[]> rows = new ArrayList<>();
            int total = 0, est = 0;
            for (Conn c : ctx.connections) {
                total++;
                if (c.state.equals("ESTABLISHED")) est++;
                boolean local = !c.hasRemote() || c.remoteIp.startsWith("127.") || c.remoteIp.equals("::1");
                if (hideListen.isSelected() && local) continue;
                if (onlyEst.isSelected() && !c.state.equals("ESTABLISHED")) continue;
                if (hidePrivate.isSelected() && Util.isPrivateOrLocal(c.remoteIp)) continue;
                GeoService.GeoInfo g = c.hasRemote() ? geo.geo(c.remoteIp) : null;
                String h = c.hasRemote() ? geo.hostname(c.remoteIp) : "";
                boolean priv = Util.isPrivateOrLocal(c.remoteIp);
                String country = g != null ? g.country : (priv && c.hasRemote() ? "區域網路" : "");
                String city = g != null ? g.city : "";
                String owner = g != null ? g.owner() : "";
                PacketCapture.Counter rc = cap && c.hasRemote() ? ctx.capture.byRemote.get(c.remoteIp) : null;
                Object[] r = {c.proto, c.hasRemote() ? Conn.addr(c.remoteIp, c.remotePort) : "*", h == null ? "…" : h, country, city, owner,
                        stateName(c.state), HostRecord.serviceName(c.hasRemote() ? c.remotePort : c.localPort), c.process, c.pid > 0 ? c.pid : null,
                        Conn.addr(c.localIp, c.localPort), rc == null ? 0.0 : (double) rc.rateRx, rc == null ? 0.0 : (double) rc.rateTx};
                if (!match(q, r)) continue;
                rows.add(r);
            }
            UiUtil.update(liveTable, live, rows, 1);
            summary.setText("共 " + total + " 條連線（已建立 " + est + " 條），顯示 " + rows.size() + " 條。在列上按右鍵可以 ping、路由追蹤或查看地圖。");
        } else if (tick % 2 == 0 || q.length() > 0) {
            List<Object[]> rows = new ArrayList<>();
            for (HostRecord hr : ctx.hosts.values()) {
                if (hidePrivate.isSelected() && Util.isPrivateOrLocal(hr.ip)) continue;
                GeoService.GeoInfo g = geo.geo(hr.ip);
                String h = geo.hostname(hr.ip);
                PacketCapture.Counter rc = cap ? ctx.capture.byRemote.get(hr.ip) : null;
                boolean priv = Util.isPrivateOrLocal(hr.ip);
                Object[] r;
                synchronized (hr) {
                    r = new Object[]{hr.ip, h == null ? "…" : h, g != null ? g.country : priv ? "區域網路" : "",
                            g != null ? (g.region + (g.city.isEmpty() || g.city.equals(g.region) ? "" : " / " + g.city)) : "",
                            g != null ? g.owner() : "", g != null ? g.as : "", hr.firstSeen, hr.lastSeen, hr.connCount,
                            hr.portsString(), hr.processString(), rc == null ? 0.0 : (double) rc.rx.sum(), rc == null ? 0.0 : (double) rc.tx.sum(),
                            hr.active ? "● 連線中" : ""};
                }
                if (!match(q, r)) continue;
                rows.add(r);
            }
            rows.sort((a, b) -> Long.compare((Long) b[7], (Long) a[7]));
            UiUtil.update(histTable, hist, rows, 0);
            summary.setText("歷史上共連過 " + ctx.hosts.size() + " 台主機（紀錄保存在本機）。"
                    + (Settings.geoOnline() ? (geo.lastError().isEmpty() ? "" : "　位置查詢錯誤：" + geo.lastError()) : "　線上位置查詢已關閉（設定中可開啟）。"));
        }
    }

    static String stateName(String s) {
        switch (s) {
            case "ESTABLISHED": return "已建立";
            case "LISTEN": return "等待連入";
            case "TIME_WAIT": return "結束等待";
            case "CLOSE_WAIT": return "等待關閉";
            case "SYN_SENT": return "連線中";
            case "SYN_RCVD": case "SYN_RECV": return "接受中";
            case "FIN_WAIT1": case "FIN_WAIT2": return "關閉中";
            case "": return "";
            default: return s;
        }
    }
}

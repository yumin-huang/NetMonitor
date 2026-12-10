package netmon.ui;

import netmon.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.net.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** 區域網路：網卡資訊、閘道 / DNS / Wi-Fi、家中裝置掃描、ARP 表。 */
public class LanPanel extends RefreshPanel {
    private final AppContext ctx = AppContext.get();
    private final JTabbedPane tabs = new JTabbedPane();

    // 基本資訊
    private final UiUtil.RowModel infoModel = new UiUtil.RowModel(new String[]{"項目", "內容"}, null);
    private final JTable infoTable = UiUtil.table(infoModel);
    // 網卡
    private final UiUtil.RowModel nicModel = new UiUtil.RowModel(
            new String[]{"名稱", "說明", "狀態", "類型", "MAC", "IPv4", "IPv6", "MTU", "連結速度", "錯誤", "丟棄"}, null);
    private final JTable nicTable = UiUtil.table(nicModel);
    // 掃描
    private final JComboBox<String> subnetBox = new JComboBox<>();
    private final List<InterfaceAddress> subnets = new ArrayList<>();
    private final JButton scanBtn = new JButton("開始掃描");
    private final JProgressBar scanProg = new JProgressBar(0, 100);
    private final UiUtil.RowModel devModel = new UiUtil.RowModel(
            new String[]{"IP 位址", "裝置類型（推測）", "主機名稱", "MAC 位址", "製造商", "延遲", "開啟的連接埠"},
            new Class<?>[]{String.class, String.class, String.class, String.class, String.class, Double.class, String.class});
    private final JTable devTable = UiUtil.table(devModel);
    private final Map<String, LanScanner.Device> devices = new ConcurrentHashMap<>();
    private AtomicBoolean scanCancel;
    private final JLabel scanInfo = UiUtil.muted(" ");
    // ARP
    private final UiUtil.RowModel arpModel = new UiUtil.RowModel(new String[]{"IP 位址", "MAC 位址", "介面"}, null);
    private final JTable arpTable = UiUtil.table(arpModel);
    private boolean loaded;

    public LanPanel() {
        super(new BorderLayout(0, 12));
        setBorder(new EmptyBorder(22, 26, 22, 26));
        add(UiUtil.header("區域網路", "你家的網路長什麼樣子？路由器、DNS、Wi-Fi 訊號，以及有哪些裝置連在同一個網路上。"), BorderLayout.NORTH);

        JPanel info = new JPanel(new BorderLayout(0, 8));
        info.setOpaque(false);
        info.add(UiUtil.flow(UiUtil.button("重新整理", e -> loadInfo()), UiUtil.help(Glossary.GATEWAY)), BorderLayout.NORTH);
        UiUtil.widths(infoTable, 200, 700);
        info.add(UiUtil.card(infoTable), BorderLayout.CENTER);
        tabs.addTab("基本資訊", info);

        JPanel nic = new JPanel(new BorderLayout(0, 8));
        nic.setOpaque(false);
        nic.add(UiUtil.flow(UiUtil.button("重新整理", e -> loadNics()), UiUtil.button("匯出 CSV", e -> UiUtil.exportCsv(this, nicTable, "網路介面"))), BorderLayout.NORTH);
        UiUtil.widths(nicTable, 150, 240, 60, 120, 140, 130, 260, 60, 90, 60, 60);
        nic.add(UiUtil.card(nicTable), BorderLayout.CENTER);
        tabs.addTab("網路介面", nic);

        JPanel scan = new JPanel(new BorderLayout(0, 8));
        scan.setOpaque(false);
        UiUtil.primary(scanBtn);
        scanBtn.addActionListener(e -> toggleScan());
        scanProg.setPreferredSize(new Dimension(200, 6));
        JPanel scanTop = new JPanel(new BorderLayout());
        scanTop.setOpaque(false);
        scanTop.add(UiUtil.flow(new JLabel("網段："), subnetBox, scanBtn, scanProg,
                UiUtil.button("匯出 CSV", e -> UiUtil.exportCsv(this, devTable, "區域網路裝置"))), BorderLayout.NORTH);
        scanTop.add(UiUtil.flow(scanInfo), BorderLayout.SOUTH);
        scan.add(scanTop, BorderLayout.NORTH);
        UiUtil.widths(devTable, 120, 200, 200, 140, 200, 70, 220);
        UiUtil.setRenderer(devTable, 5, new UiUtil.MsRenderer(20, 100));
        scan.add(UiUtil.card(devTable), BorderLayout.CENTER);
        tabs.addTab("裝置掃描", scan);

        JPanel arp = new JPanel(new BorderLayout(0, 8));
        arp.setOpaque(false);
        arp.add(UiUtil.flow(UiUtil.button("重新整理", e -> loadArp()), UiUtil.muted("ARP 表：電腦最近通訊過的區域網路裝置（IP ↔ 實體位址）")), BorderLayout.NORTH);
        arp.add(UiUtil.card(arpTable), BorderLayout.CENTER);
        tabs.addTab("ARP 表", arp);
        add(tabs, BorderLayout.CENTER);
        scanInfo.setText("只會掃描你自己所在的網段。掃描會對每個位址送出 ping 與少量連線測試，請只在你有權管理的網路上使用。");
    }

    @Override
    public void onShow() {
        if (loaded) return;
        loaded = true;
        loadInfo(); loadNics(); loadArp();
        subnets.clear();
        subnetBox.removeAllItems();
        for (InterfaceAddress ia : NetInfo.localIpv4()) {
            subnets.add(ia);
            List<String> r = LanScanner.range(ia);
            subnetBox.addItem(ia.getAddress().getHostAddress() + "/" + ia.getNetworkPrefixLength()
                    + "（" + (r.isEmpty() ? "" : r.get(0) + " ~ " + r.get(r.size() - 1)) + "，" + r.size() + " 個位址）");
        }
    }

    private void loadInfo() {
        infoModel.setRows(Collections.singletonList(new Object[]{"讀取中…", ""}));
        ctx.runAsync(() -> {
            List<Object[]> rows = new ArrayList<>();
            String gw = NetInfo.defaultGateway();
            rows.add(new Object[]{"預設閘道（路由器）", gw == null ? "找不到" : gw});
            List<NetInfo.ArpEntry> arp = NetInfo.arpTable();
            for (NetInfo.ArpEntry e : arp) if (e.ip.equals(gw)) rows.add(new Object[]{"路由器 MAC", e.mac});
            rows.add(new Object[]{"DNS 伺服器", String.join("、", NetInfo.dnsServers())});
            for (InterfaceAddress ia : NetInfo.localIpv4())
                rows.add(new Object[]{"本機 IPv4", ia.getAddress().getHostAddress() + "/" + ia.getNetworkPrefixLength()});
            GeoService.GeoInfo p = Settings.geoOnline() ? NetInfo.publicInfo() : null;
            if (p != null) {
                ctx.publicInfo = p;
                rows.add(new Object[]{"公網 IP", p.ip});
                rows.add(new Object[]{"網路業者 (ISP)", p.isp});
                rows.add(new Object[]{"組織 / AS", p.org + "　" + p.as});
                rows.add(new Object[]{"大約位置", p.location()});
                if (Util.isPrivateOrLocal(p.ip)) rows.add(new Object[]{"注意", "公網 IP 是私有位址"});
            } else rows.add(new Object[]{"公網 IP", Settings.geoOnline() ? "查詢失敗" : "線上查詢已關閉"});
            NetInfo.WifiInfo w = NetInfo.wifiInfo();
            if (w.connected || !w.raw.isEmpty()) {
                rows.add(new Object[]{"── Wi-Fi ──", ""});
                if (w.signal >= 0) rows.add(new Object[]{"Wi-Fi 訊號強度", w.signal + "%　" + (w.signal >= 75 ? "（良好）" : w.signal >= 50 ? "（普通）" : "（弱，容易造成延遲不穩）")});
                for (Map.Entry<String, String> e : w.raw.entrySet()) rows.add(new Object[]{e.getKey(), e.getValue()});
            }
            SwingUtilities.invokeLater(() -> infoModel.setRows(rows));
        });
    }

    private void loadNics() {
        ctx.runAsync(() -> {
            List<Object[]> rows = new ArrayList<>();
            Map<String, netmon.win.WinNative.IfStat> win = new HashMap<>();
            List<netmon.win.WinNative.IfStat> st = netmon.win.WinNative.interfaces();
            if (st != null) for (netmon.win.WinNative.IfStat s : st) win.put(s.description, s);
            try {
                for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                    StringBuilder v4 = new StringBuilder(), v6 = new StringBuilder();
                    for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                        String a = Util.normalizeIp(ia.getAddress().getHostAddress()) + "/" + ia.getNetworkPrefixLength();
                        StringBuilder t = ia.getAddress() instanceof Inet4Address ? v4 : v6;
                        if (t.length() > 0) t.append(", ");
                        t.append(a);
                    }
                    if (!ni.isUp() && v4.length() == 0 && v6.length() == 0) continue;
                    String mac = "";
                    byte[] hw = ni.getHardwareAddress();
                    if (hw != null) { StringBuilder sb = new StringBuilder(); for (byte b : hw) { if (sb.length() > 0) sb.append(':'); sb.append(String.format("%02X", b)); } mac = sb.toString(); }
                    netmon.win.WinNative.IfStat s = win.get(ni.getDisplayName());
                    rows.add(new Object[]{s != null ? s.alias : ni.getName(), ni.getDisplayName(), ni.isUp() ? "啟用" : "停用",
                            s != null ? s.typeName() : ni.isLoopback() ? "迴路" : ni.isVirtual() ? "虛擬" : "",
                            mac, v4.toString(), v6.toString(), ni.getMTU(),
                            s != null && s.speedRx > 0 ? Util.formatBits(s.speedRx / 8.0) : "",
                            s != null ? String.valueOf(s.rxErrors + s.txErrors) : "", s != null ? String.valueOf(s.rxDiscards + s.txDiscards) : ""});
                }
            } catch (Exception ignored) {}
            SwingUtilities.invokeLater(() -> nicModel.setRows(rows));
        });
    }

    private void loadArp() {
        ctx.runAsync(() -> {
            List<Object[]> rows = new ArrayList<>();
            for (NetInfo.ArpEntry e : NetInfo.arpTable()) rows.add(new Object[]{e.ip, e.mac, e.iface});
            SwingUtilities.invokeLater(() -> arpModel.setRows(rows));
        });
    }

    private void toggleScan() {
        if (scanCancel != null) { scanCancel.set(true); return; }
        int idx = subnetBox.getSelectedIndex();
        if (idx < 0 || idx >= subnets.size()) return;
        InterfaceAddress ia = subnets.get(idx);
        devices.clear();
        devModel.setRows(new ArrayList<>());
        scanCancel = new AtomicBoolean(false);
        AtomicBoolean c = scanCancel;
        scanBtn.setText("停止");
        Thread t = new Thread(() -> {
            new LanScanner().scan(ia, d -> devices.put(d.ip, d), p -> SwingUtilities.invokeLater(() -> scanProg.setValue(p)), c);
            SwingUtilities.invokeLater(() -> { scanCancel = null; scanBtn.setText("開始掃描"); scanProg.setValue(100); refreshDevices(); loadArp(); });
        }, "lan-scan");
        t.setDaemon(true);
        t.start();
    }

    private void refreshDevices() {
        List<Object[]> rows = new ArrayList<>();
        for (LanScanner.Device d : devices.values()) {
            StringBuilder ports = new StringBuilder();
            for (int p : d.openPorts) {
                if (ports.length() > 0) ports.append(", ");
                String sn = HostRecord.serviceName(p);
                ports.append(p).append(sn.isEmpty() ? "" : " " + sn);
            }
            rows.add(new Object[]{d.ip, d.guess.isEmpty() ? "…" : d.guess, d.hostname, d.mac, d.vendor, d.rtt, ports.toString()});
        }
        rows.sort(Comparator.comparingLong(r -> ipNum((String) r[0])));
        UiUtil.update(devTable, devModel, rows, 0);
        scanInfo.setText("找到 " + rows.size() + " 台裝置。" + (scanCancel != null ? "掃描中…" : "裝置類型是依連接埠與製造商推測，僅供參考。"));
    }

    private static long ipNum(String ip) {
        long n = 0;
        for (String p : ip.split("\\.")) { try { n = n * 256 + Integer.parseInt(p); } catch (Exception e) { return 0; } }
        return n;
    }

    @Override
    public void refresh() { if (scanCancel != null || devModel.getRowCount() != devices.size()) refreshDevices(); }
}

package netmon.ui;

import netmon.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/** 設定視窗。 */
public class SettingsDialog extends JDialog {
    public SettingsDialog(Frame owner) {
        super(owner, "設定", true);
        AppContext ctx = AppContext.get();
        JPanel root = new JPanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBorder(new EmptyBorder(20, 22, 16, 22));
        root.setBackground(Theme.BG);

        JCheckBox geo = new JCheckBox("啟用線上 IP 位置查詢（ip-api.com）", Settings.geoOnline());
        JCheckBox capture = new JCheckBox("啟動時自動開始封包擷取（需要 Npcap）", Settings.captureAuto());
        JCheckBox tray = new JCheckBox("關閉視窗時縮到系統匣，繼續在背景監測", Settings.minimizeToTray());
        JCheckBox notify = new JCheckBox("網路異常時顯示通知", Settings.alertNotify());
        JCheckBox dark = new JCheckBox("深色模式", Settings.darkTheme());
        JComboBox<String> method = new JComboBox<>(new String[]{"ICMP", "TCP:443", "TCP:80", "TCP:53"});
        method.setEditable(true);
        method.setSelectedItem(Settings.pingMethod());
        JSpinner interval = new JSpinner(new SpinnerNumberModel(Settings.pingIntervalMs(), 200, 10000, 100));
        JSpinner window = new JSpinner(new SpinnerNumberModel(Settings.statsWindow(), 10, 3600, 10));
        JSpinner lat = new JSpinner(new SpinnerNumberModel(Settings.alertLatency(), 10, 2000, 10));
        JSpinner loss = new JSpinner(new SpinnerNumberModel(Settings.alertLoss(), 0.5, 100, 0.5));
        JSpinner jit = new JSpinner(new SpinnerNumberModel(Settings.alertJitter(), 1, 1000, 1));

        root.add(section("隱私", geo, UiUtil.muted("<html><div style='width:420px'>開啟後，你連線過的公開 IP 位址會送到 ip-api.com 查詢國家、城市與網路業者；"
                + "區域網路位址不會送出。關閉後只會顯示主機名稱（反向 DNS）。</div></html>")));
        root.add(Box.createVerticalStrut(12));
        root.add(section("延遲監測", row("探測方式", method, UiUtil.help("<b>ICMP</b>：一般的 ping，最常用。<br><b>TCP:連接埠</b>：測量建立 TCP 連線的時間，適合會阻擋 ping 的網路。")),
                row("探測間隔（毫秒）", interval, null), row("統計最近幾次", window, null)));
        root.add(Box.createVerticalStrut(12));
        root.add(section("異常警示門檻", row("平均延遲超過（ms）", lat, null), row("封包遺失超過（%）", loss, null), row("抖動超過（ms）", jit, null), notify));
        root.add(Box.createVerticalStrut(12));
        root.add(section("一般", capture, tray, dark,
                UiUtil.flow(UiUtil.button("開啟資料資料夾", e -> { try { Desktop.getDesktop().open(Util.dataDir()); } catch (Exception ex) { UiUtil.copy(Util.dataDir().getAbsolutePath()); } }),
                        UiUtil.muted(Util.dataDir().getAbsolutePath()))));

        JButton ok = new JButton("儲存");
        UiUtil.primary(ok);
        JButton cancel = new JButton("取消");
        cancel.addActionListener(e -> dispose());
        ok.addActionListener(e -> {
            boolean themeChanged = dark.isSelected() != Settings.darkTheme();
            boolean timingChanged = (int) interval.getValue() != Settings.pingIntervalMs() || (int) window.getValue() != Settings.statsWindow();
            Settings.set("geo.online", geo.isSelected());
            Settings.set("capture.auto", capture.isSelected());
            Settings.set("ui.tray", tray.isSelected());
            Settings.set("alert.notify", notify.isSelected());
            Settings.set("ui.dark", dark.isSelected());
            Settings.set("ping.method", String.valueOf(method.getSelectedItem()).trim());
            Settings.set("ping.interval", interval.getValue());
            Settings.set("ping.window", window.getValue());
            Settings.set("alert.latency", lat.getValue());
            Settings.set("alert.loss", loss.getValue());
            Settings.set("alert.jitter", jit.getValue());
            ctx.geo.setOnlineEnabled(geo.isSelected());
            for (PingTarget t : ctx.targets) t.method = Settings.pingMethod();
            dispose();
            if (themeChanged) MainFrame.get().rebuild();
            else if (timingChanged) JOptionPane.showMessageDialog(getOwner(), "探測間隔與統計次數會在下次啟動程式時生效。");
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(cancel);
        buttons.add(ok);
        root.add(Box.createVerticalStrut(14));
        buttons.setAlignmentX(LEFT_ALIGNMENT);
        root.add(buttons);
        setContentPane(new JScrollPane(root) {{ setBorder(BorderFactory.createEmptyBorder()); }});
        getRootPane().setDefaultButton(ok);
        pack();
        setSize(Math.max(560, getWidth()), Math.min(760, getHeight() + 20));
        setLocationRelativeTo(owner);
    }

    private static JPanel section(String title, Component... cs) {
        RoundPanel p = new RoundPanel(null, Theme.RADIUS_MD);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(new EmptyBorder(14, 16, 14, 16));
        JLabel t = new JLabel(title);
        t.setFont(Theme.font(Font.BOLD, 14f));
        t.setAlignmentX(LEFT_ALIGNMENT);
        p.add(t);
        p.add(Box.createVerticalStrut(8));
        for (Component c : cs) {
            if (c instanceof JComponent) { ((JComponent) c).setAlignmentX(LEFT_ALIGNMENT); ((JComponent) c).setOpaque(false); }
            p.add(c);
        }
        p.setAlignmentX(LEFT_ALIGNMENT);
        return p;
    }

    private static JPanel row(String label, JComponent field, JComponent help) {
        JPanel r = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        r.setOpaque(false);
        JLabel l = new JLabel(label);
        l.setPreferredSize(new Dimension(160, l.getPreferredSize().height));
        r.add(l);
        field.setPreferredSize(new Dimension(120, field.getPreferredSize().height));
        r.add(field);
        if (help != null) r.add(help);
        return r;
    }
}

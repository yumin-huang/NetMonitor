package netmon.ui;

import netmon.*;

import javax.swing.*;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;

/** 主視窗：頂部膠囊導覽（取自 yuminhuang.dev 的導覽設計）+ 分頁內容 + 系統匣。 */
public class MainFrame extends JFrame {
    private static MainFrame instance;
    public static MainFrame get() { return instance; }

    private final AppContext ctx = AppContext.get();
    private final Map<String, RefreshPanel> pages = new LinkedHashMap<>();
    private final Set<String> shown = new HashSet<>();
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);
    private final PillNav nav = new PillNav();
    private final JLabel status = new JLabel(" ");
    private String current = "overview";
    private Timer timer;
    private static TrayIcon trayIcon;
    private static boolean trayHintShown;

    public static void launch() {
        System.setProperty("flatlaf.useWindowDecorations", "true");
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("sun.java2d.uiScale.enabled", "true");
        SwingUtilities.invokeLater(() -> {
            Theme.apply(Settings.darkTheme());
            AppContext.get().start();
            instance = new MainFrame();
            instance.setVisible(true);
            installTray();
        });
    }

    private MainFrame() {
        super(App.NAME);
        setIconImages(Arrays.asList(icon(16), icon(32), icon(64), icon(128)));
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) { close(); } });
        getRootPane().putClientProperty("JRootPane.titleBarBackground", Theme.BG);
        getRootPane().putClientProperty("JRootPane.titleBarForeground", Theme.TEXT);

        pages.put("overview", new OverviewPanel());
        pages.put("traffic", new TrafficPanel());
        pages.put("usage", new UsagePanel());
        pages.put("process", new ProcessPanel());
        pages.put("conns", new ConnectionsPanel());
        pages.put("quality", new QualityPanel());
        pages.put("game", new GamePanel());
        pages.put("diag", new DiagnosisPanel());
        pages.put("lan", new LanPanel());
        pages.put("tools", new ToolsPanel());
        pages.put("learn", new LearnPanel());
        String[][] labels = {{"overview", "總覽"}, {"traffic", "流量"}, {"usage", "用量"}, {"process", "程式"}, {"conns", "連線"},
                {"quality", "品質"}, {"game", "遊戲"}, {"diag", "診斷"}, {"lan", "區網"}, {"tools", "工具"}, {"learn", "小學堂"}};
        for (String[] l : labels) nav.add(l[0], l[1]);
        for (Map.Entry<String, RefreshPanel> e : pages.entrySet()) {
            e.getValue().setOpaque(true);
            e.getValue().setBackground(Theme.BG);
            content.add(e.getValue(), e.getKey());
        }
        content.setBackground(Theme.BG);
        nav.onSelect(this::show);

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Theme.BG);
        header.setBorder(new EmptyBorder(14, 24, 6, 24));
        JLabel title = new JLabel("NetMonitor", new ImageIcon(icon(24)), SwingConstants.LEFT);
        title.setIconTextGap(8);
        title.setFont(Theme.font(Font.BOLD, 17f));
        title.setForeground(Theme.TEXT);
        JPanel navWrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        navWrap.setOpaque(false);
        navWrap.add(nav);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        right.setOpaque(false);
        right.add(circleButton(new GlyphIcon(Theme.dark ? GlyphIcon.SUN : GlyphIcon.MOON), "切換深色 / 淺色", e -> { Settings.set("ui.dark", !Theme.dark); rebuild(); }));
        right.add(circleButton(new GlyphIcon(GlyphIcon.GEAR), "設定", e -> new SettingsDialog(this).setVisible(true)));
        title.setPreferredSize(new Dimension(Math.max(title.getPreferredSize().width, 150), 44));
        right.setPreferredSize(new Dimension(150, 44));
        header.add(title, BorderLayout.WEST);
        header.add(navWrap, BorderLayout.CENTER);
        header.add(right, BorderLayout.EAST);

        status.setForeground(Theme.TEXT2);
        status.setFont(Theme.font(Font.PLAIN, 12f));
        JPanel foot = new JPanel(new BorderLayout());
        foot.setBackground(Theme.BG);
        foot.setBorder(new EmptyBorder(4, 28, 8, 28));
        foot.add(status, BorderLayout.WEST);
        JLabel ver = new JLabel("v" + App.VERSION);
        ver.setForeground(Theme.TEXT3);
        ver.setFont(Theme.font(Font.PLAIN, 12f));
        foot.add(ver, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.BG);
        root.add(header, BorderLayout.NORTH);
        root.add(content, BorderLayout.CENTER);
        root.add(foot, BorderLayout.SOUTH);
        setContentPane(root);

        setMinimumSize(new Dimension(1180, 760));
        Rectangle scr = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1440, scr.width - 40), Math.min(920, scr.height - 40));
        setLocationRelativeTo(null);

        ctx.addEventListener(e -> {
            if (!Settings.alertNotify() || trayIcon == null || !e.level.equals("警告")) return;
            trayIcon.displayMessage("網路異常：" + e.source, e.message, TrayIcon.MessageType.WARNING);
        });
        timer = new Timer(1000, e -> tick());
        timer.start();
        show("overview");
        SwingUtilities.invokeLater(this::tick);
    }

    private JButton circleButton(Icon icon, String tip, ActionListener l) {
        JButton b = new JButton(icon);
        b.setToolTipText(tip);
        b.putClientProperty("JButton.buttonType", "roundRect");
        b.setFocusable(false);
        b.setPreferredSize(new Dimension(38, 38));
        b.setMargin(new Insets(0, 0, 0, 0));
        b.addActionListener(l);
        return b;
    }

    public void show(String key) {
        if (!pages.containsKey(key)) return;
        current = key;
        cards.show(content, key);
        if (!key.equals(nav.selectedKey())) nav.select(key);
        RefreshPanel p = pages.get(key);
        if (shown.add(key)) p.onShow();
        p.refresh();
    }

    public void openMtr(String host) {
        show("tools");
        ((ToolsPanel) pages.get("tools")).openMtr(host);
    }

    private int ticks;

    private void tick() {
        ticks++;
        RefreshPanel p = pages.get(current);
        if (p != null && isVisible()) { try { p.refresh(); } catch (Exception ex) { ex.printStackTrace(); } }
        PacketCapture cap = ctx.capture;
        String capText = cap.isRunning() ? "● 封包擷取中" : cap.state() == PacketCapture.State.NOT_INSTALLED ? "○ 未安裝 Npcap（程式流量功能停用）"
                : cap.state() == PacketCapture.State.NO_PERMISSION ? "○ 封包擷取權限不足" : "○ 封包擷取未啟動";
        status.setText(capText + "　·　" + (Settings.geoOnline() ? "位置查詢：開啟" : "位置查詢：關閉")
                + "　·　↓ " + Util.formatRate(ctx.rateRx) + "　↑ " + Util.formatRate(ctx.rateTx));
        if (trayIcon != null && ticks % 2 == 0) {
            PingTarget t = null;
            for (PingTarget x : ctx.targets) if (!x.host.equals("閘道")) { t = x; break; }
            trayIcon.setToolTip("NetMonitor\n↓ " + Util.formatRate(ctx.rateRx) + "  ↑ " + Util.formatRate(ctx.rateTx)
                    + (t == null ? "" : "\n延遲 " + Util.formatMs(t.stats().avg)));
        }
    }

    /** 重新建立視窗（切換主題時）。 */
    public void rebuild() {
        Rectangle b = getBounds();
        String cur = current;
        timer.stop();
        dispose();
        Theme.apply(Settings.darkTheme());
        instance = new MainFrame();
        instance.setBounds(b);
        instance.show(cur);
        instance.setVisible(true);
        if (trayIcon != null) trayIcon.setImage(icon(32));
    }

    private void close() {
        if (trayIcon != null && Settings.minimizeToTray()) {
            setVisible(false);
            if (!trayHintShown) {
                trayHintShown = true;
                trayIcon.displayMessage("NetMonitor 仍在背景監測", "雙擊系統匣圖示可重新開啟；在圖示上按右鍵選「結束」可完全關閉。", TrayIcon.MessageType.INFO);
            }
        } else exit();
    }

    static void exit() {
        AppContext.get().usage.save();
        AppContext.get().saveHosts();
        GeoService.get().saveCache();
        System.exit(0);
    }

    private static void installTray() {
        if (!SystemTray.isSupported()) return;
        try {
            PopupMenu menu = new PopupMenu();
            MenuItem open = new MenuItem("開啟 NetMonitor");
            open.addActionListener(e -> SwingUtilities.invokeLater(() -> { instance.setVisible(true); instance.setState(Frame.NORMAL); instance.toFront(); }));
            MenuItem diag = new MenuItem("卡頓診斷");
            diag.addActionListener(e -> SwingUtilities.invokeLater(() -> { instance.setVisible(true); instance.show("diag"); instance.toFront(); }));
            MenuItem quit = new MenuItem("結束");
            quit.addActionListener(e -> exit());
            menu.add(open); menu.add(diag); menu.addSeparator(); menu.add(quit);
            trayIcon = new TrayIcon(icon(32), "NetMonitor", menu);
            trayIcon.setImageAutoSize(true);
            trayIcon.addActionListener(e -> SwingUtilities.invokeLater(() -> { instance.setVisible(true); instance.setState(Frame.NORMAL); instance.toFront(); }));
            SystemTray.getSystemTray().add(trayIcon);
        } catch (Exception ignored) {
            trayIcon = null;
        }
    }

    /** 以程式繪製的圖示：藍色圓角方塊 + 上下箭頭與波形。 */
    public static BufferedImage icon(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        float s = size;
        g.setPaint(new GradientPaint(0, 0, new Color(0x2997FF), s, s, new Color(0x0058B0)));
        g.fill(new RoundRectangle2D.Float(0, 0, s, s, s * 0.45f, s * 0.45f));
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(Math.max(1.4f, s * 0.085f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        java.awt.geom.Path2D p = new java.awt.geom.Path2D.Float();
        p.moveTo(s * 0.18, s * 0.58);
        p.lineTo(s * 0.34, s * 0.58);
        p.lineTo(s * 0.43, s * 0.34);
        p.lineTo(s * 0.55, s * 0.76);
        p.lineTo(s * 0.64, s * 0.50);
        p.lineTo(s * 0.82, s * 0.50);
        g.draw(p);
        g.dispose();
        return img;
    }

    /** 以程式繪製的線條圖示（不依賴字型）。 */
    static final class GlyphIcon implements Icon {
        static final int SUN = 0, MOON = 1, GEAR = 2;
        private final int type;
        GlyphIcon(int type) { this.type = type; }
        public int getIconWidth() { return 18; }
        public int getIconHeight() { return 18; }
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.translate(x, y);
            g.setColor(Theme.TEXT);
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (type == SUN) {
                g.draw(new java.awt.geom.Ellipse2D.Float(5.5f, 5.5f, 7, 7));
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    g.draw(new java.awt.geom.Line2D.Double(9 + Math.cos(a) * 6, 9 + Math.sin(a) * 6, 9 + Math.cos(a) * 8, 9 + Math.sin(a) * 8));
                }
            } else if (type == MOON) {
                java.awt.geom.Area a = new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Float(2.5f, 2.5f, 13, 13));
                a.subtract(new java.awt.geom.Area(new java.awt.geom.Ellipse2D.Float(7f, 0f, 12, 12)));
                g.fill(a);
            } else {
                java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
                int teeth = 8;
                for (int i = 0; i < teeth * 2; i++) {
                    double a1 = Math.PI * 2 * i / (teeth * 2), a2 = Math.PI * 2 * (i + 1) / (teeth * 2);
                    double r = i % 2 == 0 ? 8 : 6.2;
                    if (i == 0) p.moveTo(9 + Math.cos(a1) * r, 9 + Math.sin(a1) * r); else p.lineTo(9 + Math.cos(a1) * r, 9 + Math.sin(a1) * r);
                    p.lineTo(9 + Math.cos(a2) * r, 9 + Math.sin(a2) * r);
                }
                p.closePath();
                g.draw(p);
                g.draw(new java.awt.geom.Ellipse2D.Float(6.3f, 6.3f, 5.4f, 5.4f));
            }
            g.dispose();
        }
    }

    /** 給其他元件取得目前所有分頁（測試用） */
    List<String> pageKeys() { return new ArrayList<>(pages.keySet()); }
}

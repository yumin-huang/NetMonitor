package netmon.ui;

import javax.swing.*;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.geom.*;

/** 網路小學堂：用動畫與白話解釋「延遲 ≠ 頻寬」。 */
public class LearnPanel extends RefreshPanel {

    public LearnPanel() {
        super(new BorderLayout(0, 12));
        setBorder(new EmptyBorder(22, 26, 22, 26));
        add(UiUtil.header("網路小學堂", "為什麼網速升級了，打遊戲還是一樣卡？三分鐘搞懂延遲與頻寬。"), BorderLayout.NORTH);

        JPanel content = new ScrollPanel();
        content.setOpaque(false);
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));

        RaceDemo demo = new RaceDemo();
        RoundPanel demoCard = new RoundPanel(new BorderLayout(0, 10));
        JLabel dt = new JLabel("動手看看：哪條路比較快？");
        dt.setFont(Theme.font(Font.BOLD, 17f));
        JPanel seg = UiUtil.flow();
        JToggleButton b1 = new JToggleButton("送出 1 個遊戲封包", true), b2 = new JToggleButton("下載一部 5 GB 的電影");
        ButtonGroup g = new ButtonGroup();
        g.add(b1); g.add(b2);
        for (JToggleButton b : new JToggleButton[]{b1, b2}) { b.putClientProperty("JButton.buttonType", "roundRect"); seg.add(b); }
        b1.addActionListener(e -> demo.play(false));
        b2.addActionListener(e -> demo.play(true));
        seg.add(UiUtil.button("重新播放", e -> demo.replay()));
        JPanel dh = new JPanel(new BorderLayout());
        dh.setOpaque(false);
        dh.add(dt, BorderLayout.NORTH);
        dh.add(seg, BorderLayout.SOUTH);
        demoCard.add(dh, BorderLayout.NORTH);
        demoCard.add(demo, BorderLayout.CENTER);
        demoCard.setAlignmentX(LEFT_ALIGNMENT);
        demoCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 380));
        content.add(demoCard);
        content.add(Box.createVerticalStrut(14));

        JEditorPane html = new JEditorPane("text/html", article());
        html.setEditable(false);
        html.setOpaque(false);
        html.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        html.setFont(Theme.font(Font.PLAIN, 14f));
        ((javax.swing.text.DefaultCaret) html.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        RoundPanel art = new RoundPanel(new BorderLayout());
        art.setBorder(new EmptyBorder(18, 24, 18, 24));
        art.add(html);
        art.setAlignmentX(LEFT_ALIGNMENT);
        content.add(art);

        JScrollPane sp = new JScrollPane(content);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getViewport().setOpaque(false);
        sp.setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(18);
        add(sp, BorderLayout.CENTER);
        SwingUtilities.invokeLater(() -> { demo.play(false); sp.getVerticalScrollBar().setValue(0); });
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    }

    /** 寬度跟隨視窗，讓文字自動換行 */
    static class ScrollPanel extends JPanel implements Scrollable {
        public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 18; }
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height - 40; }
        public boolean getScrollableTracksViewportWidth() { return true; }
        public boolean getScrollableTracksViewportHeight() { return false; }
    }

    private String article() {
        String t = Theme.hex(Theme.TEXT), m = Theme.hex(Theme.TEXT2), a = Theme.hex(Theme.ACCENT), line = Theme.hex(Theme.SEPARATOR);
        String th = "style='text-align:left;color:" + m + ";border-bottom:1px solid " + line + ";padding:6px'";
        String td = "style='border-bottom:1px solid " + line + ";padding:6px'";
        return "<html><body style='font-family:" + Theme.fontFamily + ";color:" + t + ";font-size:14pt'>"
                + "<h2 style='margin-top:0'>一句話：頻寬是「路有多寬」，延遲是「路有多遠」</h2>"
                + "<p>想像你要把東西從台北送到高雄：</p><ul>"
                + "<li><b style='color:" + a + "'>頻寬（網速、Mbps）</b>＝高速公路有幾線道。線道越多，同一時間能跑越多車——適合<b>大量</b>運送（下載檔案、看 4K 影片）。</li>"
                + "<li><b style='color:" + a + "'>延遲（Ping、ms）</b>＝一台車從出發到抵達要多久。路再寬，台北到高雄還是要開那麼久——這決定<b>反應速度</b>（遊戲、視訊）。</li></ul>"
                + "<p>把 4 線道拓寬成 8 線道，<b>單一台車並不會更快到</b>。同樣地，把網速從 100M 升級到 1000M，<b>遊戲的 ping 通常不會變低</b>。</p>"

                + "<h2>遊戲到底需要多少頻寬？</h2>"
                + "<table width='100%' cellspacing='0'><tr><th " + th + ">活動</th><th " + th + ">需要的頻寬</th><th " + th + ">對延遲的要求</th><th " + th + ">最在意</th></tr>"
                + "<tr><td " + td + ">線上遊戲（LOL、特戰、APEX…）</td><td " + td + ">0.1 ~ 1 Mbps</td><td " + td + "><b>越低越好</b>，&lt; 60 ms</td><td " + td + ">延遲、抖動、遺失</td></tr>"
                + "<tr><td " + td + ">視訊通話（Meet、Teams）</td><td " + td + ">1 ~ 4 Mbps</td><td " + td + ">&lt; 150 ms</td><td " + td + ">抖動、遺失</td></tr>"
                + "<tr><td " + td + ">雲端遊戲（GeForce NOW）</td><td " + td + ">15 ~ 45 Mbps</td><td " + td + ">&lt; 40 ms</td><td " + td + ">兩者都要</td></tr>"
                + "<tr><td " + td + ">4K 影片串流</td><td " + td + ">15 ~ 25 Mbps</td><td " + td + ">幾乎不在意</td><td " + td + ">頻寬</td></tr>"
                + "<tr><td " + td + ">下載遊戲、大檔案</td><td " + td + ">越大越快</td><td " + td + ">不在意</td><td " + td + ">頻寬</td></tr></table>"
                + "<p style='color:" + m + "'>所以 100 Mbps 的方案，同時打遊戲 + 看 4K 影片也綽綽有餘。</p>"

                + "<h2>那遊戲為什麼會卡？常見的四個真兇</h2><ol>"
                + "<li><b>距離太遠</b>：光在光纖中每秒約跑 20 萬公里。台灣到美西約 1 萬公里，來回<b>最快也要 100 ms 以上</b>——這是物理限制，換多快的網路都一樣。→ 選近一點的伺服器。</li>"
                + "<li><b>Wi-Fi 不穩</b>：無線訊號受牆壁、干擾、距離影響，封包需要重送，延遲就忽高忽低（抖動）。→ 打遊戲用網路線最有感。</li>"
                + "<li><b>網路塞車（Bufferbloat）</b>：家人在下載或看影片，把網路塞滿，路由器裡的封包大排長龍，你的遊戲封包也要排隊。→ 路由器開啟 SQM / QoS。這是頻寬「看起來」會影響遊戲的唯一情況——但解法是排隊管理，不是加大頻寬。</li>"
                + "<li><b>路由繞路</b>：業者的線路沒有走最短的路（例如到日本卻先繞去美國）。→ 用本軟體的 MTR 找出從哪一站開始變慢，或考慮遊戲加速器。</li></ol>"

                + "<h2>看懂本軟體的數字</h2>"
                + "<table width='100%' cellspacing='0'><tr><th " + th + ">指標</th><th " + th + ">白話意思</th><th " + th + ">理想</th><th " + th + ">有感</th></tr>"
                + "<tr><td " + td + "><b>延遲 / Ping</b></td><td " + td + ">封包來回一趟的時間</td><td " + td + ">&lt; 30 ms</td><td " + td + ">&gt; 100 ms</td></tr>"
                + "<tr><td " + td + "><b>抖動 Jitter</b></td><td " + td + ">延遲忽快忽慢的程度</td><td " + td + ">&lt; 5 ms</td><td " + td + ">&gt; 30 ms</td></tr>"
                + "<tr><td " + td + "><b>封包遺失 Loss</b></td><td " + td + ">送出去卻沒回來的比例</td><td " + td + ">0%</td><td " + td + ">&gt; 2%</td></tr>"
                + "<tr><td " + td + "><b>Bufferbloat</b></td><td " + td + ">網路塞滿時延遲增加多少</td><td " + td + ">A / A+</td><td " + td + ">C 以下</td></tr>"
                + "<tr><td " + td + "><b>MOS</b></td><td " + td + ">即時通訊品質分數（1~4.5）</td><td " + td + ">&gt; 4.0</td><td " + td + ">&lt; 3.6</td></tr></table>"

                + "<h2>常見迷思</h2>"
                + "<p><b>Q：網速測試 500 Mbps，為什麼打遊戲還是 80 ms？</b><br>A：網速測試量的是頻寬。80 ms 主要來自距離與路由，跟 500M 無關。看看「遊戲分析」頁的「物理最低延遲」就知道下限在哪。</p>"
                + "<p><b>Q：換 DNS 可以降低 ping 嗎？</b><br>A：不行。DNS 只在「開始連線」時查一次網址，遊戲進行中完全不會用到。</p>"
                + "<p><b>Q：遊戲加速器有用嗎？</b><br>A：只有在「路由繞路」或「業者國際線路壅塞」時有用；如果問題是 Wi-Fi 或距離，加速器幫不上忙。</p>"
                + "<p><b>Q：5G / 光纖一定比較低延遲嗎？</b><br>A：光纖通常延遲低且穩定；行動網路受基地台負載影響，抖動較大。</p>"

                + "<h2>建議使用流程</h2><ol>"
                + "<li>覺得卡的時候，先跑一次 <b>「卡頓診斷」</b>，看問題在哪一段。</li>"
                + "<li>打遊戲時打開 <b>「遊戲分析」</b>，看伺服器在哪、延遲是否合理。</li>"
                + "<li>在 <b>「網路品質」</b> 長時間掛著，記錄什麼時段會變差，必要時把報告給業者看。</li></ol>"
                + "</body></html>";
    }

    @Override public void refresh() {}

    /** 兩條路賽跑的動畫：寬而遠 vs 窄而近。 */
    static class RaceDemo extends JComponent {
        // A：1000 Mbps 但伺服器在美國（180 ms）；B：100 Mbps 伺服器在台灣（12 ms）
        private static final double A_BW = 1000, A_LAT = 180, B_BW = 100, B_LAT = 12;
        private boolean download;
        private long start;
        private final Timer timer = new Timer(16, e -> repaint());

        RaceDemo() { setPreferredSize(new Dimension(800, 270)); setOpaque(false); }

        void play(boolean dl) { download = dl; replay(); }
        void replay() { start = System.currentTimeMillis(); timer.start(); }

        /** 完成時間（秒） */
        private double time(double bw, double lat) {
            double bytes = download ? 5e9 : 100; // 遊戲封包約 100 bytes
            return lat / 1000.0 + bytes * 8 / (bw * 1e6);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth();
            double ta = time(A_BW, A_LAT), tb = time(B_BW, B_LAT);
            double slow = Math.max(ta, tb);
            double anim = 3.2; // 慢的那條花 3.2 秒播完
            double elapsed = (System.currentTimeMillis() - start) / 1000.0 / anim * slow;
            if (elapsed > slow * 1.15) timer.stop();
            int left = 190, right = 150, roadW = w - left - right;
            lane(g, 20, "寬但遠的路", "1000 Mbps｜伺服器在美國", 8, ta, elapsed, left, roadW, Theme.ACCENT);
            lane(g, 140, "窄但近的路", "100 Mbps｜伺服器在台灣", 1, tb, elapsed, left, roadW, Theme.GREEN);
            g.dispose();
        }

        private void lane(Graphics2D g, int y, String title, String sub, int lanes, double total, double elapsed,
                          int left, int roadW, Color color) {
            g.setFont(Theme.font(Font.BOLD, 15f));
            g.setColor(Theme.TEXT);
            g.drawString(title, 0, y + 22);
            g.setFont(Theme.font(Font.PLAIN, 12f));
            g.setColor(Theme.TEXT2);
            g.drawString(sub, 0, y + 42);
            int roadH = 12 + lanes * 9;
            int ry = y + 34 - roadH / 2;
            g.setColor(Theme.FILL);
            g.fill(new RoundRectangle2D.Float(left, ry, roadW, roadH, roadH, roadH));
            // 線道分隔虛線
            g.setColor(Theme.alpha(Theme.TEXT2, 60));
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[]{8f, 8f}, 0f));
            for (int i = 1; i < lanes; i++) {
                float ly = ry + 6 + i * ((roadH - 12) / (float) lanes);
                g.draw(new Line2D.Float(left + 12, ly, left + roadW - 12, ly));
            }
            g.setStroke(new BasicStroke(1f));
            double f = Math.min(1, elapsed / total);
            if (download) {
                g.setColor(Theme.alpha(color, 170));
                g.fill(new RoundRectangle2D.Float(left, ry, (float) (roadW * f), roadH, roadH, roadH));
            } else {
                float cx = (float) (left + 10 + (roadW - 20) * f);
                g.setColor(color);
                g.fill(new Ellipse2D.Float(cx - 9, y + 25, 18, 18));
            }
            g.setFont(Theme.font(Font.BOLD, 16f));
            g.setColor(f >= 1 ? color : Theme.TEXT2);
            String tt = f >= 1 ? "抵達 " + fmt(total) : fmt(Math.min(elapsed, total));
            g.drawString(tt, left + roadW + 16, y + 40);
            if (f >= 1 && !download && total < 0.05) {
                g.setFont(Theme.font(Font.PLAIN, 12f));
                g.setColor(Theme.TEXT2);
            }
            // 說明文字
            if (elapsed > Math.max(time(A_BW, A_LAT), time(B_BW, B_LAT)) && y > 100) {
                g.setFont(Theme.font(Font.PLAIN, 13.5f));
                g.setColor(Theme.TEXT);
                String msg = download
                        ? "下載大檔案時，寬的路（頻寬大）快很多——這時候頻寬才是重點。"
                        : "遊戲封包很小（約 100 bytes），路再寬也沒差：近的路快了 15 倍！這就是延遲。";
                g.drawString(msg, 0, y + 100);
            }
        }

        private static String fmt(double s) {
            if (s < 1) return String.format("%.0f ms", s * 1000);
            if (s < 120) return String.format("%.1f 秒", s);
            return String.format("%.1f 分鐘", s / 60);
        }
    }
}

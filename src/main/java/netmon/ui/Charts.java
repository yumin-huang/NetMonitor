package netmon.ui;

import netmon.*;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Path2D;
import java.util.*;
import java.util.List;
import java.util.function.DoubleFunction;

/** 不依賴外部函式庫的簡易圖表元件。 */
public final class Charts {
    private Charts() {}

    // 由 Theme.apply() 設定
    public static Color BG = Color.WHITE, GRID = new Color(0xD2D2D7), TEXT = new Color(0x6E6E73), TITLE = new Color(0x1D1D1F);
    public static Color DOWN = new Color(0x007AFF), UP = new Color(0xFF9500);
    public static Color[] PALETTE = {new Color(0x007AFF), new Color(0xFF9500), new Color(0x34C759), new Color(0xFF375F),
            new Color(0xBF5AF2), new Color(0x5AC8FA), new Color(0xFFD60A), new Color(0x5E5CE6)};

    /** 圓角卡片背景 */
    static void paintCard(Graphics2D g, int w, int h) {
        java.awt.geom.RoundRectangle2D r = new java.awt.geom.RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, Theme.RADIUS_L * 2f, Theme.RADIUS_L * 2f);
        g.setColor(BG);
        g.fill(r);
        if (Theme.RING != null) { g.setColor(Theme.RING); g.draw(r); }
    }

    static double niceMax(double v) {
        if (v <= 0 || Double.isNaN(v)) return 1;
        double exp = Math.pow(10, Math.floor(Math.log10(v)));
        double f = v / exp;
        double nf = f <= 1 ? 1 : f <= 2 ? 2 : f <= 2.5 ? 2.5 : f <= 5 ? 5 : 10;
        return nf * exp;
    }

    static void setup(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    /** 即時折線圖。NaN 代表遺失，畫成紅色刻度。 */
    public static class LineChart extends JComponent {
        public static final class Series {
            final String name; final Color color; final RingBuffer data; final boolean fill;
            Series(String n, Color c, RingBuffer d, boolean f) { name = n; color = c; data = d; fill = f; }
        }

        private final List<Series> series = new ArrayList<>();
        private final String title;
        private final DoubleFunction<String> yFmt;
        private int visible;
        private boolean binaryScale;

        public LineChart(String title, int visiblePoints, DoubleFunction<String> yFmt) {
            this.title = title; this.visible = visiblePoints; this.yFmt = yFmt;
            setOpaque(false);
            setPreferredSize(new Dimension(600, 220));
        }

        public void setBinaryScale(boolean b) { binaryScale = b; }
        public void setVisiblePoints(int n) { visible = n; repaint(); }

        public synchronized void clearSeries() { series.clear(); }
        public synchronized int seriesCount() { return series.size(); }
        public synchronized void addSeries(String name, Color c, RingBuffer data, boolean fill) {
            series.add(new Series(name, c, data, fill));
        }

        @Override
        protected synchronized void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            setup(g);
            int w = getWidth(), h = getHeight();
            paintCard(g, w, h);
            int left = 84, right = 18, top = 40, bottom = 28;
            int pw = w - left - right, ph = h - top - bottom;
            if (pw < 20 || ph < 20) { g.dispose(); return; }

            List<double[]> snaps = new ArrayList<>();
            double max = 0;
            for (Series s : series) {
                double[] d = s.data.snapshot();
                if (d.length > visible) d = Arrays.copyOfRange(d, d.length - visible, d.length);
                snaps.add(d);
                for (double v : d) if (!Double.isNaN(v)) max = Math.max(max, v);
            }
            if (binaryScale && max > 0) {
                double unit = 1;
                while (max / unit >= 1024) unit *= 1024;
                max = niceMax(max / unit) * unit;
            } else max = niceMax(max);

            g.setFont(Theme.font(Font.PLAIN, 11f));
            FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i <= 4; i++) {
                int y = top + ph - ph * i / 4;
                g.setColor(GRID);
                g.drawLine(left, y, left + pw, y);
                g.setColor(TEXT);
                String lbl = yFmt.apply(max * i / 4);
                g.drawString(lbl, left - 6 - fm.stringWidth(lbl), y + 4);
            }
            for (int i = 0; i <= 6; i++) {
                int x = left + pw * i / 6;
                g.setColor(TEXT);
                int sec = visible - visible * i / 6;
                String lbl = sec == 0 ? "現在" : (sec >= 120 ? (sec / 60) + " 分前" : sec + " 秒前");
                g.drawString(lbl, x - fm.stringWidth(lbl) / 2, top + ph + 16);
            }

            for (int si = 0; si < series.size(); si++) {
                Series s = series.get(si);
                double[] d = snaps.get(si);
                Path2D path = null;
                double step = visible > 1 ? (double) pw / (visible - 1) : pw;
                int offset = visible - d.length;
                double firstX = -1, lastX = -1;
                for (int i = 0; i < d.length; i++) {
                    double x = left + (offset + i) * step;
                    if (Double.isNaN(d[i])) {
                        g.setColor(Theme.RED == null ? new Color(0xFF3B30) : Theme.RED);
                        g.fillRect((int) x - 1, top + ph - 6, 3, 6);
                        if (path != null) { drawPath(g, path, s, firstX, lastX, top + ph); path = null; }
                        continue;
                    }
                    double y = top + ph - Math.min(1, d[i] / max) * ph;
                    if (path == null) { path = new Path2D.Double(); path.moveTo(x, y); firstX = x; }
                    else path.lineTo(x, y);
                    lastX = x;
                }
                if (path != null) drawPath(g, path, s, firstX, lastX, top + ph);
            }

            // 標題與圖例
            g.setFont(Theme.font(Font.BOLD, 14f));
            g.setColor(TITLE);
            g.drawString(title, 18, 26);
            int lx = 18 + g.getFontMetrics().stringWidth(title) + 22;
            g.setFont(Theme.font(Font.PLAIN, 12f));
            for (Series s : series) {
                g.setColor(s.color);
                g.fillOval(lx, 17, 9, 9);
                g.setColor(TEXT);
                g.drawString(s.name, lx + 14, 26);
                lx += 28 + g.getFontMetrics().stringWidth(s.name);
            }
            g.dispose();
        }

        private void drawPath(Graphics2D g, Path2D path, Series s, double x0, double x1, double baseY) {
            if (s.fill) {
                Path2D area = (Path2D) path.clone();
                area.lineTo(x1, baseY);
                area.lineTo(x0, baseY);
                area.closePath();
                double topY = area.getBounds2D().getMinY();
                g.setPaint(new GradientPaint(0, (float) topY, new Color(s.color.getRed(), s.color.getGreen(), s.color.getBlue(), 90),
                        0, (float) baseY, new Color(s.color.getRed(), s.color.getGreen(), s.color.getBlue(), 5)));
                g.fill(area);
            }
            g.setColor(s.color);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path);
        }
    }

    /** 分組長條圖（下載 / 上傳）。 */
    public static class BarChart extends JComponent {
        private String[] labels = new String[0];
        private double[][] values = new double[0][];
        private String[] names = {"下載", "上傳"};
        private Color[] colors = {DOWN, UP};
        private final String title;

        public BarChart(String title) { this.title = title; setOpaque(false); setPreferredSize(new Dimension(600, 260)); }

        public void setData(String[] labels, double[][] values) {
            this.labels = labels; this.values = values; repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            setup(g);
            int w = getWidth(), h = getHeight();
            paintCard(g, w, h);
            int left = 84, right = 18, top = 42, bottom = 40;
            int pw = w - left - right, ph = h - top - bottom;
            double max = 0;
            for (double[] v : values) for (double x : v) max = Math.max(max, x);
            double unit = 1;
            while (max / unit >= 1024) unit *= 1024;
            max = niceMax(max / unit) * unit;
            g.setFont(Theme.font(Font.PLAIN, 11f));
            FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i <= 4; i++) {
                int y = top + ph - ph * i / 4;
                g.setColor(GRID);
                g.drawLine(left, y, left + pw, y);
                g.setColor(TEXT);
                String lbl = Util.formatBytes(max * i / 4);
                g.drawString(lbl, left - 6 - fm.stringWidth(lbl), y + 4);
            }
            int n = labels.length;
            if (n > 0 && pw > 0) {
                double slot = (double) pw / n;
                double bw = Math.max(1, slot * 0.38);
                int labelEvery = Math.max(1, (int) Math.ceil(fm.stringWidth("0000-00-00") * 1.2 / slot));
                for (int i = 0; i < n; i++) {
                    double x = left + i * slot + slot * 0.1;
                    for (int s = 0; s < values[i].length && s < 2; s++) {
                        double bh = max == 0 ? 0 : values[i][s] / max * ph;
                        g.setColor(colors[s]);
                        int bwi = (int) Math.ceil(bw), bhi = (int) Math.ceil(bh);
                        g.fillRoundRect((int) (x + s * bw), (int) (top + ph - bh), bwi, bhi + 4, Math.min(6, bwi), Math.min(6, bwi));
                    }
                    if (i % labelEvery == 0) {
                        g.setColor(TEXT);
                        String l = labels[i];
                        g.drawString(l, (int) (left + i * slot + slot / 2 - fm.stringWidth(l) / 2.0), top + ph + 16);
                    }
                }
            }
            g.setFont(Theme.font(Font.BOLD, 14f));
            g.setColor(TITLE);
            g.drawString(title, 18, 26);
            int lx = 18 + g.getFontMetrics().stringWidth(title) + 22;
            g.setFont(Theme.font(Font.PLAIN, 12f));
            for (int s = 0; s < 2; s++) {
                g.setColor(colors[s]);
                g.fillOval(lx, 17, 9, 9);
                g.setColor(TEXT);
                g.drawString(names[s], lx + 14, 26);
                lx += 28 + g.getFontMetrics().stringWidth(names[s]);
            }
            g.dispose();
        }
    }
}

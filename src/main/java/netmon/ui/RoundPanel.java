package netmon.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;

/**
 * 圓角卡片（對應 yuminhuang.dev 的 surface + ring）：
 * 靜態容器只有 1px 的淡邊框，不加陰影；陰影只留給浮起/可互動的元素。
 */
public class RoundPanel extends JPanel {
    private final int radius;
    private Color fill;
    private boolean ring = true;

    public RoundPanel(LayoutManager l) { this(l, Theme.RADIUS_L); }

    public RoundPanel(LayoutManager l, int radius) {
        super(l);
        this.radius = radius;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(18, 20, 18, 20));
    }

    public void setFill(Color c) { fill = c; repaint(); }
    public void setRing(boolean r) { ring = r; repaint(); }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        int w = getWidth(), h = getHeight();
        Color base = fill != null ? fill : Theme.CARD;
        g.setColor(base);
        g.fill(new RoundRectangle2D.Float(0, 0, w, h, radius * 2f, radius * 2f));
        if (ring) {
            g.setColor(Theme.RING);
            g.setStroke(new BasicStroke(1f));
            g.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, radius * 2f, radius * 2f));
        }
        g.dispose();
    }
}

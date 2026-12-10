package netmon.ui;

import javax.swing.*;
import javax.swing.Timer;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * 膠囊形分段導覽（對應 yuminhuang.dev 的 .nav-tabs-links / .tab-item）：
 * 淡灰軌道（--fill）+ 選取項目為白色浮起滑塊（--thumb + --thumb-shadow），
 * 預設淺灰字、滑過變深色字；選取不使用強調色。滑塊切換時有平滑動畫。
 */
public class PillNav extends JComponent {
    private final List<String> keys = new ArrayList<>(), labels = new ArrayList<>();
    private final List<Rectangle> bounds = new ArrayList<>();
    private int selected = 0, hover = -1;
    private float thumbX = -1, thumbW = 0, targetX, targetW;
    private final Timer anim;
    private Consumer<String> listener;
    private static final int TRACK_H = 44, ITEM_H = 36, PAD = 4, ITEM_PADX = 15, GAP = 2;

    public PillNav() {
        setFont(Theme.font(Font.PLAIN, 14f));
        anim = new Timer(15, e -> step());
        MouseAdapter m = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent e) { int h = hit(e.getPoint()); if (h != hover) { hover = h; repaint(); } }
            @Override public void mouseExited(MouseEvent e) { hover = -1; repaint(); }
            @Override public void mousePressed(MouseEvent e) { int h = hit(e.getPoint()); if (h >= 0) select(h, true); }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    public void add(String key, String label) { keys.add(key); labels.add(label); layoutItems(); }
    public void onSelect(Consumer<String> l) { listener = l; }
    public String selectedKey() { return keys.get(selected); }

    public void select(String key) { int i = keys.indexOf(key); if (i >= 0) select(i, true); }

    private void select(int i, boolean notify) {
        selected = i;
        layoutItems();
        Rectangle r = bounds.get(i);
        targetX = r.x; targetW = r.width;
        if (thumbX < 0) { thumbX = targetX; thumbW = targetW; }
        anim.start();
        repaint();
        if (notify && listener != null) listener.accept(keys.get(i));
    }

    private void step() {
        // 先快後慢（近似 --ease-standard）
        thumbX += (targetX - thumbX) * 0.28f;
        thumbW += (targetW - thumbW) * 0.28f;
        if (Math.abs(targetX - thumbX) < 0.5f && Math.abs(targetW - thumbW) < 0.5f) { thumbX = targetX; thumbW = targetW; anim.stop(); }
        repaint();
    }

    private int hit(Point p) {
        for (int i = 0; i < bounds.size(); i++) if (bounds.get(i).contains(p)) return i;
        return -1;
    }

    private void layoutItems() {
        bounds.clear();
        FontMetrics fm = getFontMetrics(getFont());
        int x = PAD;
        for (String l : labels) {
            int w = fm.stringWidth(l) + ITEM_PADX * 2;
            bounds.add(new Rectangle(x, PAD, w, ITEM_H));
            x += w + GAP;
        }
        Dimension d = new Dimension(x - GAP + PAD, TRACK_H);
        setPreferredSize(d);
        setMinimumSize(d);
        if (!bounds.isEmpty() && selected < bounds.size() && !anim.isRunning()) {
            targetX = bounds.get(selected).x; targetW = bounds.get(selected).width;
            thumbX = targetX; thumbW = targetW;
        }
        revalidate();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Dimension d = getPreferredSize();
        int ox = (getWidth() - d.width) / 2, oy = (getHeight() - d.height) / 2;
        g.translate(ox, oy);
        // 軌道
        g.setColor(Theme.FILL);
        g.fill(new RoundRectangle2D.Float(0, 0, d.width, TRACK_H, TRACK_H, TRACK_H));
        // 滑塊陰影 0 1px 2px rgb(0 0 0 / .12)
        if (!Theme.dark) {
            g.setColor(new Color(0, 0, 0, 14));
            g.fill(new RoundRectangle2D.Float(thumbX, PAD + 1.5f, thumbW, ITEM_H, ITEM_H, ITEM_H));
            g.setColor(new Color(0, 0, 0, 10));
            g.fill(new RoundRectangle2D.Float(thumbX - 0.5f, PAD + 0.5f, thumbW + 1, ITEM_H + 1, ITEM_H, ITEM_H));
        }
        g.setColor(Theme.THUMB);
        g.fill(new RoundRectangle2D.Float(thumbX, PAD, thumbW, ITEM_H, ITEM_H, ITEM_H));
        // 文字
        g.setFont(getFont());
        FontMetrics fm = g.getFontMetrics();
        for (int i = 0; i < labels.size(); i++) {
            Rectangle r = bounds.get(i);
            g.setColor(i == selected || i == hover ? Theme.TEXT : Theme.TEXT2);
            String l = labels.get(i);
            g.drawString(l, r.x + (r.width - fm.stringWidth(l)) / 2, r.y + (r.height + fm.getAscent() - fm.getDescent()) / 2);
        }
        g.dispose();
    }

    @Override
    public void addNotify() { super.addNotify(); layoutItems(); }
}

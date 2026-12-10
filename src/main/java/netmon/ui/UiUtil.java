package netmon.ui;

import netmon.Util;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;

/** 介面共用工具。 */
public final class UiUtil {
    private UiUtil() {}

    public static Color GOOD = new Color(0x34C759), WARN = new Color(0xFF9500), BAD = new Color(0xFF3B30), INFO = new Color(0x007AFF);

    // ---------------- 表格 ----------------
    public static class RowModel extends AbstractTableModel {
        private final String[] cols;
        private final Class<?>[] types;
        private List<Object[]> rows = new ArrayList<>();

        public RowModel(String[] cols, Class<?>[] types) { this.cols = cols; this.types = types; }
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Class<?> getColumnClass(int c) { return types != null && c < types.length ? types[c] : Object.class; }
        @Override public Object getValueAt(int r, int c) { return r < rows.size() ? rows.get(r)[c] : null; }
        public Object[] row(int r) { return rows.get(r); }
        public List<Object[]> rows() { return rows; }
        public void setRows(List<Object[]> r) { rows = r; fireTableDataChanged(); }
    }

    /** 建立可排序表格。 */
    public static JTable table(RowModel m) {
        JTable t = new JTable(m);
        t.setAutoCreateRowSorter(true);
        t.setFillsViewportHeight(true);
        t.setRowHeight(28);
        t.setShowHorizontalLines(true);
        t.setShowVerticalLines(false);
        t.setIntercellSpacing(new Dimension(0, 1));
        t.setGridColor(Theme.SEPARATOR == null ? Color.LIGHT_GRAY : Theme.SEPARATOR);
        t.setDefaultRenderer(Object.class, new TextRenderer());
        t.setDefaultRenderer(Double.class, new NumRenderer());
        t.setDefaultRenderer(Long.class, new NumRenderer());
        t.setDefaultRenderer(Integer.class, new NumRenderer());
        t.getTableHeader().setReorderingAllowed(true);
        addCopyMenu(t);
        return t;
    }

    /** 更新表格內容並保留選取列（依 keyCol 比對）。 */
    public static void update(JTable t, RowModel m, List<Object[]> rows, int keyCol) {
        Object key = null;
        int sel = t.getSelectedRow();
        if (sel >= 0 && sel < t.getRowCount()) key = m.getValueAt(t.convertRowIndexToModel(sel), keyCol);
        Point view = null;
        JViewport vp = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, t);
        if (vp != null) view = vp.getViewPosition();
        m.setRows(rows);
        if (key != null) {
            for (int i = 0; i < rows.size(); i++) {
                if (key.equals(rows.get(i)[keyCol])) {
                    int v = t.convertRowIndexToView(i);
                    if (v >= 0) t.setRowSelectionInterval(v, v);
                    break;
                }
            }
        }
        if (vp != null && view != null) vp.setViewPosition(view);
    }

    public static void widths(JTable t, int... w) {
        for (int i = 0; i < w.length && i < t.getColumnCount(); i++) t.getColumnModel().getColumn(i).setPreferredWidth(w[i]);
    }

    public static void setRenderer(JTable t, int col, TableCellRenderer r) { t.getColumnModel().getColumn(col).setCellRenderer(r); }

    public static class TextRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
            super.getTableCellRendererComponent(t, v == null ? "" : v, s, f, r, c);
            setToolTipText(v == null || v.toString().isEmpty() ? null : v.toString());
            setBorder(new EmptyBorder(0, 8, 0, 8));
            return this;
        }
    }

    public static class NumRenderer extends DefaultTableCellRenderer {
        { setHorizontalAlignment(RIGHT); setBorder(new EmptyBorder(0, 8, 0, 10)); }
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
            super.getTableCellRendererComponent(t, v, s, f, r, c);
            setBorder(new EmptyBorder(0, 8, 0, 10));
            return this;
        }
        @Override protected void setValue(Object v) {
            if (v instanceof Double) setText(Double.isNaN((Double) v) ? "-" : String.format("%.1f", (Double) v));
            else setText(v == null ? "" : v.toString());
        }
    }

    /** 以位元組格式顯示（排序仍依原始數值）。 */
    public static class BytesRenderer extends NumRenderer {
        private final boolean rate;
        public BytesRenderer(boolean rate) { this.rate = rate; }
        @Override protected void setValue(Object v) {
            if (v instanceof Number) {
                double d = ((Number) v).doubleValue();
                setText(rate ? (d <= 0 ? "" : Util.formatRate(d)) : Util.formatBytes(d));
            } else setText(v == null ? "" : v.toString());
        }
    }

    /** 毫秒，依數值上色。 */
    public static class MsRenderer extends NumRenderer {
        private final double warn, bad;
        public MsRenderer(double warn, double bad) { this.warn = warn; this.bad = bad; }
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
            super.getTableCellRendererComponent(t, v, s, f, r, c);
            if (!s) setForeground(colorFor(v, warn, bad, t.getForeground()));
            return this;
        }
        @Override protected void setValue(Object v) {
            setText(v instanceof Double ? Util.formatMs((Double) v) : v == null ? "" : v.toString());
        }
    }

    public static class PctRenderer extends NumRenderer {
        private final double warn, bad;
        public PctRenderer(double warn, double bad) { this.warn = warn; this.bad = bad; }
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
            super.getTableCellRendererComponent(t, v, s, f, r, c);
            if (!s) setForeground(colorFor(v, warn, bad, t.getForeground()));
            return this;
        }
        @Override protected void setValue(Object v) {
            setText(v instanceof Double ? (Double.isNaN((Double) v) ? "-" : String.format("%.1f %%", (Double) v)) : v == null ? "" : v.toString());
        }
    }

    public static class TimeRenderer extends NumRenderer {
        { setHorizontalAlignment(LEFT); }
        @Override protected void setValue(Object v) { setText(v instanceof Long ? Util.formatTime((Long) v) : v == null ? "" : v.toString()); }
    }

    static Color colorFor(Object v, double warn, double bad, Color def) {
        if (!(v instanceof Number)) return def;
        double d = ((Number) v).doubleValue();
        if (Double.isNaN(d)) return def;
        return d >= bad ? BAD : d >= warn ? WARN : def;
    }

    private static void addCopyMenu(JTable t) {
        t.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { maybe(e); }
            @Override public void mouseReleased(MouseEvent e) { maybe(e); }
            private void maybe(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int r = t.rowAtPoint(e.getPoint());
                if (r >= 0 && !t.isRowSelected(r)) t.setRowSelectionInterval(r, r);
                JPopupMenu menu = t.getComponentPopupMenu() != null ? t.getComponentPopupMenu() : new JPopupMenu();
                if (t.getComponentPopupMenu() == null) {
                    JMenuItem copy = new JMenuItem("複製此列");
                    copy.addActionListener(a -> copyRows(t));
                    menu.add(copy);
                    menu.show(t, e.getX(), e.getY());
                }
            }
        });
    }

    public static void copyRows(JTable t) {
        StringBuilder sb = new StringBuilder();
        for (int r : t.getSelectedRows()) {
            for (int c = 0; c < t.getColumnCount(); c++) {
                if (c > 0) sb.append('\t');
                Object v = t.getValueAt(r, c);
                sb.append(display(t, r, c, v));
            }
            sb.append('\n');
        }
        copy(sb.toString());
    }

    private static String display(JTable t, int r, int c, Object v) {
        Component comp = t.getCellRenderer(r, c).getTableCellRendererComponent(t, v, false, false, r, c);
        return comp instanceof JLabel ? ((JLabel) comp).getText() : String.valueOf(v);
    }

    public static void copy(String s) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(s), null);
    }

    /** 匯出表格為 CSV（UTF-8 含 BOM，Excel 可直接開啟）。 */
    public static void exportCsv(Component parent, JTable t, String defaultName) {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(defaultName + ".csv"));
        if (fc.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        try (Writer w = new OutputStreamWriter(new FileOutputStream(fc.getSelectedFile()), StandardCharsets.UTF_8)) {
            w.write('﻿');
            for (int c = 0; c < t.getColumnCount(); c++) { if (c > 0) w.write(','); w.write(Util.csvEscape(t.getColumnName(c))); }
            w.write("\r\n");
            for (int r = 0; r < t.getRowCount(); r++) {
                for (int c = 0; c < t.getColumnCount(); c++) {
                    if (c > 0) w.write(',');
                    w.write(Util.csvEscape(display(t, r, c, t.getValueAt(r, c))));
                }
                w.write("\r\n");
            }
            JOptionPane.showMessageDialog(parent, "已匯出：" + fc.getSelectedFile().getAbsolutePath());
        } catch (IOException e) {
            JOptionPane.showMessageDialog(parent, "匯出失敗：" + e.getMessage(), "錯誤", JOptionPane.ERROR_MESSAGE);
        }
    }

    public static void saveText(Component parent, String text, String defaultName) {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(defaultName));
        if (fc.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        try (Writer w = new OutputStreamWriter(new FileOutputStream(fc.getSelectedFile()), StandardCharsets.UTF_8)) {
            w.write(text);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(parent, "儲存失敗：" + e.getMessage(), "錯誤", JOptionPane.ERROR_MESSAGE);
        }
    }

    // ---------------- 版面 ----------------
    public static JScrollPane scroll(Component c) {
        JScrollPane s = new JScrollPane(c);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.getViewport().setBackground(Theme.CARD);
        return s;
    }

    /** 圓角卡片包住內容（表格會自動加捲軸）。 */
    public static JPanel card(Component c) {
        RoundPanel p = new RoundPanel(new BorderLayout());
        p.setBorder(new EmptyBorder(10, 12, 10, 12));
        p.add(c instanceof JTable ? scroll(c) : c);
        if (c instanceof JScrollPane) { ((JScrollPane) c).setBorder(BorderFactory.createEmptyBorder()); ((JScrollPane) c).getViewport().setBackground(Theme.CARD); }
        return p;
    }

    /** 有標題的圓角卡片。 */
    public static JPanel titled(String title, Component c) {
        RoundPanel p = new RoundPanel(new BorderLayout(0, 8));
        p.setBorder(new EmptyBorder(14, 16, 12, 16));
        JLabel t = new JLabel(title);
        t.setFont(Theme.font(Font.BOLD, 14f));
        t.setForeground(Theme.TEXT);
        p.add(t, BorderLayout.NORTH);
        if (c instanceof JScrollPane) { ((JScrollPane) c).setBorder(BorderFactory.createEmptyBorder()); ((JScrollPane) c).getViewport().setBackground(Theme.CARD); }
        p.add(c instanceof JTable ? scroll(c) : c, BorderLayout.CENTER);
        return p;
    }

    /** 頁面標題（大標 + 說明文字），Apple 風格。 */
    public static JPanel header(String title, String subtitle) {
        JPanel p = new JPanel(new BorderLayout(0, 2));
        p.setOpaque(false);
        JLabel t = new JLabel(title);
        t.setFont(Theme.font(Font.BOLD, 26f));
        t.setForeground(Theme.TEXT);
        p.add(t, BorderLayout.NORTH);
        if (subtitle != null) {
            JLabel s = new JLabel("<html>" + subtitle + "</html>");
            s.setFont(Theme.font(Font.PLAIN, 13f));
            s.setForeground(Theme.TEXT2);
            p.add(s, BorderLayout.CENTER);
        }
        p.setBorder(new EmptyBorder(0, 2, 10, 2));
        return p;
    }

    public static JPanel flow(Component... cs) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        p.setOpaque(false);
        for (Component c : cs) p.add(c);
        return p;
    }

    /** 主要動作按鈕：實心強調色膠囊（--accent / --on-color）。 */
    public static <T extends AbstractButton> T primary(T b) {
        b.putClientProperty("FlatLaf.style", "background: " + Theme.hex(Theme.ACCENT) + "; foreground: " + Theme.hex(Theme.ON_COLOR)
                + "; hoverBackground: " + Theme.hex(Theme.ACCENT_HOVER) + "; pressedBackground: " + Theme.hex(Theme.ACCENT_HOVER)
                + "; borderWidth: 0; focusWidth: 0; font: bold");
        return b;
    }

    public static JButton button(String text, ActionListener l) {
        JButton b = new JButton(text);
        b.addActionListener(l);
        return b;
    }

    /** 「ⓘ」說明圖示，滑鼠移上去顯示白話說明。 */
    public static JLabel help(String html) {
        JLabel l = new JLabel(" ⓘ ");
        l.setFont(Theme.font(Font.PLAIN, 14f));
        l.setForeground(INFO);
        l.setToolTipText("<html><div style='width:320px'>" + html + "</div></html>");
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                JOptionPane.showMessageDialog(l, new JLabel("<html><div style='width:380px'>" + html + "</div></html>"), "說明", JOptionPane.INFORMATION_MESSAGE);
            }
        });
        return l;
    }

    public static JLabel bold(String s, float size) {
        JLabel l = new JLabel(s);
        l.setFont(l.getFont().deriveFont(Font.BOLD, size));
        return l;
    }

    public static JLabel muted(String s) {
        JLabel l = new JLabel(s);
        l.setForeground(UIManager.getColor("Label.disabledForeground"));
        return l;
    }

    /** 總覽用的數值卡片。 */
    public static class Card extends RoundPanel {
        public final JLabel value = new JLabel("-"), sub = new JLabel(" ");
        private final JLabel title;

        public Card(String titleText, String helpHtml) {
            super(new BorderLayout(0, 4));
            setBorder(new EmptyBorder(14, 18, 14, 18));
            title = new JLabel(titleText);
            title.setFont(Theme.font(Font.PLAIN, 12.5f));
            title.setForeground(Theme.TEXT2);
            JPanel top = new JPanel(new BorderLayout());
            top.setOpaque(false);
            top.add(title, BorderLayout.WEST);
            if (helpHtml != null) top.add(help(helpHtml), BorderLayout.EAST);
            value.setFont(Theme.font(Font.BOLD, 24f));
            sub.setForeground(Theme.TEXT2);
            sub.setFont(Theme.font(Font.PLAIN, 11.5f));
            add(top, BorderLayout.NORTH);
            add(value, BorderLayout.CENTER);
            add(sub, BorderLayout.SOUTH);
        }

        public void set(String v, String s, Color c) {
            value.setText(v);
            // 文字太長時自動縮小字級
            float size = 24f;
            int avail = Math.max(60, getWidth() - 36);
            while (size > 14f && value.getFontMetrics(Theme.font(Font.BOLD, size)).stringWidth(v) > avail) size -= 1f;
            value.setFont(Theme.font(Font.BOLD, size));
            sub.setText(s == null || s.isEmpty() ? " " : s);
            value.setForeground(c == null ? Theme.TEXT : c);
        }
    }

    public static void openUrl(String url) {
        try { Desktop.getDesktop().browse(new java.net.URI(url)); }
        catch (Exception e) { copy(url); JOptionPane.showMessageDialog(null, "無法開啟瀏覽器，網址已複製：\n" + url); }
    }

    public static JLabel link(String text, String url) {
        JLabel l = new JLabel("<html><a href='#'>" + text + "</a></html>");
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { openUrl(url); } });
        return l;
    }

    /** 可自動換行的 HTML 文字（寬度跟隨容器）。 */
    public static JEditorPane htmlText(float size) {
        JEditorPane p = new JEditorPane("text/html", "");
        p.setEditable(false);
        p.setOpaque(false);
        p.setFocusable(false);
        p.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        p.setFont(Theme.font(Font.PLAIN, size));
        p.setForeground(Theme.TEXT);
        p.setBorder(null);
        return p;
    }

    public static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    /** 延遲品質的白話評語 */
    public static String latencyWord(double ms) {
        if (Double.isNaN(ms)) return "無回應";
        if (ms < 30) return "極佳";
        if (ms < 60) return "良好";
        if (ms < 100) return "可接受";
        if (ms < 150) return "偏高";
        return "很高";
    }

    public static Color latencyColor(double ms) {
        if (Double.isNaN(ms)) return BAD;
        return ms < 60 ? GOOD : ms < 120 ? WARN : BAD;
    }
}

package netmon.ui;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import com.formdev.flatlaf.themes.FlatMacLightLaf;

import javax.swing.*;
import java.awt.*;
import java.util.*;

/**
 * Apple 風格的設計系統：大量留白、大圓角卡片、細分隔線、系統藍強調色、SF/蘋方/微軟正黑字體。
 */
public final class Theme {
    private Theme() {}

    public static boolean dark;
    // 設計變數取自 yuminhuang.dev（style.css 的 :root）
    public static Color BG, CARD, CARD_HOVER, TEXT, TEXT2, TEXT3, SEPARATOR, RING, FILL, THUMB, ACCENT, ACCENT_HOVER, ACCENT_SOFT,
            SIDEBAR, SELECTION_TEXT, ON_COLOR;
    public static final Color TEAL = new Color(0x5AC8FA), INDIGO = new Color(0x5E5CE6), PURPLE = new Color(0xBF5AF2),
            PINK = new Color(0xFF375F), YELLOW = new Color(0xFFD60A), MINT = new Color(0x63E6E2);
    public static Color GREEN, ORANGE, RED, BLUE, UP_COLOR;
    /** --radius-sm / --radius-md / --radius-l */
    public static final int RADIUS_SM = 8, RADIUS_MD = 14, RADIUS_L = 24, RADIUS = RADIUS_L;
    public static String fontFamily = "Dialog";

    public static void apply(boolean darkMode) {
        dark = darkMode;
        if (dark) {
            BG = new Color(0x000000); CARD = new Color(0x232324);
            TEXT = new Color(0xF5F5F7); TEXT2 = new Color(0x98989D); TEXT3 = new Color(0x636366);
            RING = new Color(255, 255, 255, 31);           // --border: rgb(255 255 255 / 0.12)
            FILL = new Color(255, 255, 255, 20);           // --fill:   rgb(255 255 255 / 0.08)
            THUMB = new Color(0x3A3A3C);
            ACCENT = new Color(0x2997FF); ACCENT_HOVER = new Color(0x5BB0FF);
            GREEN = new Color(0x30D158); ORANGE = new Color(0xFFD60A); RED = new Color(0xFF5A5C);
            ON_COLOR = Color.BLACK;
        } else {
            BG = new Color(0xF5F5F7); CARD = Color.WHITE;
            TEXT = new Color(0x1D1D1F); TEXT2 = new Color(0x6E6E73); TEXT3 = new Color(0xAEAEB2);
            RING = new Color(0, 0, 0, 20);                 // --border: rgb(0 0 0 / 0.08)
            FILL = new Color(0, 0, 0, 13);                 // --fill:   rgb(0 0 0 / 0.05)
            THUMB = Color.WHITE;
            ACCENT = new Color(0x0066CC); ACCENT_HOVER = new Color(0x0058B0);
            GREEN = new Color(0x167A34); ORANGE = new Color(0x946200); RED = new Color(0xD70015);
            ON_COLOR = Color.WHITE;
        }
        CARD_HOVER = blend(CARD, dark ? Color.WHITE : Color.BLACK, dark ? 0.06 : 0.03);
        SEPARATOR = blend(CARD, dark ? Color.WHITE : Color.BLACK, dark ? 0.12 : 0.08);
        SIDEBAR = BG;
        BLUE = ACCENT;
        ACCENT_SOFT = new Color(ACCENT.getRed(), ACCENT.getGreen(), ACCENT.getBlue(), dark ? 41 : 26); // --accent-tint
        SELECTION_TEXT = TEXT;

        fontFamily = pickFont();
        Map<String, String> props = new HashMap<>();
        props.put("@accentColor", hex(ACCENT));
        props.put("@background", hex(BG));
        props.put("Component.arc", "16");
        props.put("Button.arc", "999");
        props.put("TextComponent.arc", "999");
        props.put("Component.focusWidth", "1");
        props.put("Component.innerFocusWidth", "0");
        props.put("Button.borderWidth", "0");
        props.put("Button.background", hex(blend(BG, dark ? Color.WHITE : Color.BLACK, dark ? 0.10 : 0.06)));
        props.put("Button.hoverBackground", hex(blend(BG, dark ? Color.WHITE : Color.BLACK, dark ? 0.16 : 0.10)));
        props.put("Button.focusedBackground", hex(blend(BG, dark ? Color.WHITE : Color.BLACK, dark ? 0.10 : 0.06)));
        props.put("Button.margin", "6,16,6,16");
        props.put("TextField.background", hex(CARD));
        props.put("ComboBox.background", hex(CARD));
        props.put("Component.borderColor", hex(blend(CARD, dark ? Color.WHITE : Color.BLACK, dark ? 0.18 : 0.12)));
        props.put("CheckBox.arc", "6");
        props.put("ProgressBar.arc", "999");
        props.put("ScrollBar.thumbArc", "999");
        props.put("ScrollBar.thumbInsets", "2,2,2,2");
        props.put("ScrollBar.width", "10");
        props.put("TabbedPane.tabType", "card");
        props.put("TabbedPane.showTabSeparators", "false");
        props.put("TabbedPane.tabHeight", "34");
        props.put("Table.rowHeight", "28");
        props.put("Table.showHorizontalLines", "true");
        props.put("Table.showVerticalLines", "false");
        props.put("Table.intercellSpacing", "0,1");
        props.put("Table.gridColor", hex(SEPARATOR));
        props.put("Table.background", hex(CARD));
        props.put("Table.selectionBackground", hex(blend(CARD, ACCENT, dark ? 0.22 : 0.12)));
        props.put("Table.selectionForeground", hex(TEXT));
        props.put("Table.selectionInactiveBackground", hex(blend(CARD, dark ? Color.WHITE : Color.BLACK, 0.06)));
        props.put("Table.selectionInactiveForeground", hex(TEXT));
        props.put("TableHeader.background", hex(CARD));
        props.put("TableHeader.separatorColor", hex(CARD));
        props.put("TableHeader.bottomSeparatorColor", hex(SEPARATOR));
        props.put("TableHeader.foreground", hex(TEXT2));
        props.put("TableHeader.height", "30");
        props.put("ScrollPane.background", hex(CARD));
        props.put("Panel.background", hex(BG));
        props.put("SplitPane.background", hex(BG));
        props.put("SplitPaneDivider.style", "plain");
        props.put("SplitPane.dividerSize", "10");
        props.put("TitledBorder.titleColor", hex(TEXT2));
        props.put("ToolTip.background", hex(dark ? new Color(0x3A3A3C) : Color.WHITE));
        props.put("Label.disabledForeground", hex(TEXT2));
        props.put("TextArea.background", hex(CARD));
        props.put("EditorPane.background", hex(CARD));
        props.put("Button.default.background", hex(ACCENT));
        props.put("Button.default.hoverBackground", hex(ACCENT_HOVER));
        props.put("Button.default.foreground", hex(ON_COLOR));
        props.put("ProgressBar.foreground", hex(ACCENT));
        props.put("ProgressBar.background", hex(blend(CARD, dark ? Color.WHITE : Color.BLACK, 0.08)));
        props.put("Hyperlink.linkColor", hex(ACCENT));
        props.put("TabbedPane.selectedBackground", hex(CARD));
        props.put("TabbedPane.background", hex(BG));
        props.put("TabbedPane.contentAreaColor", hex(BG));
        props.put("TabbedPane.underlineColor", hex(ACCENT));
        props.put("Separator.foreground", hex(SEPARATOR));
        props.put("PopupMenu.borderCornerRadius", "12");
        props.put("Popup.borderCornerRadius", "12");
        props.put("MenuItem.selectionArc", "8");
        props.put("MenuItem.selectionInsets", "0,4,0,4");
        FlatLaf.setGlobalExtraDefaults(props);
        if (dark) FlatMacDarkLaf.setup(); else FlatMacLightLaf.setup();
        UIManager.put("defaultFont", new Font(fontFamily, Font.PLAIN, 13));

        Charts.BG = CARD; Charts.GRID = SEPARATOR; Charts.TEXT = TEXT2; Charts.TITLE = TEXT;
        Charts.DOWN = ACCENT; Charts.UP = dark ? new Color(0xFF9F0A) : new Color(0xFF9500); // Apple 系統橘
        UP_COLOR = Charts.UP;
        Charts.PALETTE = new Color[]{ACCENT, Charts.UP, dark ? new Color(0x30D158) : new Color(0x34C759), PINK, PURPLE, TEAL, INDIGO, YELLOW};
        UiUtil.GOOD = GREEN; UiUtil.WARN = ORANGE; UiUtil.BAD = RED; UiUtil.INFO = ACCENT;
    }

    private static String pickFont() {
        Set<String> avail = new HashSet<>(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String f : new String[]{"Noto Sans TC", "Noto Sans TC Medium", "PingFang TC", "Microsoft JhengHei UI", "Microsoft JhengHei", "Noto Sans CJK TC",
                "Noto Sans TC", "Source Han Sans TC", "WenQuanYi Zen Hei", "Microsoft YaHei UI"}) {
            if (avail.contains(f)) return f;
        }
        return "Dialog";
    }

    public static Font font(int style, float size) { return new Font(fontFamily, style, Math.round(size)).deriveFont(size); }

    public static Color blend(Color a, Color b, double t) {
        return new Color((int) Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /** 在卡片底色上的實心 ring 顏色（Swing 繪製時使用） */
    public static Color ringOn(Color base) { return blend(base, dark ? Color.WHITE : Color.BLACK, dark ? 0.12 : 0.08); }

    static String hex(Color c) { return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue()); }

    public static Color alpha(Color c, int a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), a); }
}

package netmon.ui;

import javax.swing.*;
import java.awt.*;

/** 每秒由主視窗呼叫 refresh() 的分頁（只在可見時更新）。 */
public abstract class RefreshPanel extends JPanel {
    protected RefreshPanel(LayoutManager l) { super(l); }
    public abstract void refresh();
    /** 分頁第一次顯示時呼叫 */
    public void onShow() {}
}

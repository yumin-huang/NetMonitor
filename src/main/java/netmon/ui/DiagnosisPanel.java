package netmon.ui;

import netmon.*;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** 卡頓診斷精靈：一鍵分段測試，並用白話告訴使用者問題在哪裡。 */
public class DiagnosisPanel extends RefreshPanel {
    private final AppContext ctx = AppContext.get();
    private final JTextField game = new JTextField(18);
    private final JCheckBox speed = new JCheckBox("包含頻寬與滿載延遲測試（約 25 秒，會暫時佔滿網路）", true);
    private final JButton start = new JButton("開始診斷");
    private final JProgressBar progress = new JProgressBar(0, 1000);
    private final JTextArea log = new JTextArea();
    private final JEditorPane result = new JEditorPane("text/html", "");
    private final JButton save = new JButton("儲存報告");
    private AtomicBoolean cancel;
    private final JSplitPane sp;
    private Diagnosis.Report last;

    public DiagnosisPanel() {
        super(new BorderLayout(0, 14));
        setBorder(new EmptyBorder(22, 26, 22, 26));
        JPanel north = new JPanel(new BorderLayout(0, 8));
        north.setOpaque(false);
        north.add(UiUtil.header("卡頓診斷", "遊戲卡、視訊斷斷續續？一鍵把網路分段檢查：電腦 → 路由器 → 電信商 → 網際網路 → 遊戲伺服器，告訴你問題出在哪一段。"), BorderLayout.NORTH);
        game.putClientProperty("JTextField.placeholderText", "遊戲伺服器 IP / 網址（選填）");
        speed.setOpaque(false);
        UiUtil.primary(start);
        start.addActionListener(e -> toggle());
        save.setEnabled(false);
        save.addActionListener(e -> { if (last != null) UiUtil.saveText(this, html(last, true), "網路診斷報告.html"); });
        progress.setPreferredSize(new Dimension(220, 6));
        north.add(UiUtil.flow(game, speed, start, save, progress), BorderLayout.CENTER);
        add(north, BorderLayout.NORTH);

        log.setEditable(false);
        log.setFont(Theme.font(Font.PLAIN, 12f));
        log.setLineWrap(true);
        log.setWrapStyleWord(true);
        log.setBorder(new EmptyBorder(4, 4, 4, 4));
        result.setEditable(false);
        result.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        result.setFont(Theme.font(Font.PLAIN, 13f));
        result.setText(intro());
        result.addHyperlinkListener(e -> { if (e.getEventType() == javax.swing.event.HyperlinkEvent.EventType.ACTIVATED) UiUtil.openUrl(e.getURL().toString()); });

        log.setBackground(Theme.CARD);
        result.setBackground(Theme.CARD);
        result.setOpaque(true);
        sp = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, UiUtil.titled("診斷結果", new JScrollPane(result)), UiUtil.titled("測試過程", new JScrollPane(log)));
        sp.setResizeWeight(0.65);
        add(sp, BorderLayout.CENTER);
    }

    private String intro() {
        return "<html><body style='font-family:" + Theme.fontFamily + ";padding:6px;color:" + Theme.hex(Theme.TEXT) + "'>"
                + "<h2 style='margin:0 0 8px 0'>按下「開始診斷」</h2>"
                + "<p style='color:" + Theme.hex(Theme.TEXT2) + "'>約需 35 秒。診斷期間請先暫停下載、影片串流，結果會比較準確。</p>"
                + "<h3>它會檢查什麼？</h3><ol>"
                + "<li><b>家裡的網路</b>：電腦到路由器（Wi-Fi 訊號、穩定度）</li>"
                + "<li><b>電信商</b>：你家到網路業者的第一站</li>"
                + "<li><b>網際網路</b>：到 Cloudflare / Google 的公共伺服器</li>"
                + "<li><b>遊戲伺服器</b>：伺服器在哪裡、距離帶來多少延遲</li>"
                + "<li><b>頻寬與 Bufferbloat</b>：網速多快？網路塞滿時延遲會變多糟？</li></ol>"
                + "<p>最後會告訴你：問題是<b>延遲</b>還是<b>頻寬</b>、出在<b>哪一段</b>、以及<b>該怎麼做</b>。</p></body></html>";
    }

    private void toggle() {
        if (cancel != null) { cancel.set(true); start.setText("停止中…"); return; }
        cancel = new AtomicBoolean(false);
        log.setText("");
        start.setText("停止");
        save.setEnabled(false);
        result.setText("<html><body style='font-family:" + Theme.fontFamily + ";padding:6px;color:" + Theme.hex(Theme.TEXT) + "'><h2>診斷中…</h2></body></html>");
        Diagnosis.Options opt = new Diagnosis.Options();
        opt.gameServer = game.getText().trim();
        opt.speedTest = speed.isSelected();
        AtomicBoolean c = cancel;
        Thread t = new Thread(() -> {
            Diagnosis.Report r = new Diagnosis().run(opt, new Diagnosis.Log() {
                public void log(String s) { SwingUtilities.invokeLater(() -> { log.append("[" + Util.clock() + "] " + s + "\n"); log.setCaretPosition(log.getDocument().getLength()); }); }
                public void progress(double f) { SwingUtilities.invokeLater(() -> progress.setValue((int) (f * 1000))); }
            }, c);
            if (r.speed != null && !Double.isNaN(r.speed.downMbps)) { Settings.set("speed.lastDown", r.speed.downMbps); Settings.set("speed.lastUp", r.speed.upMbps); }
            SwingUtilities.invokeLater(() -> {
                cancel = null;
                start.setText("開始診斷");
                if (c.get()) { result.setText(intro()); return; }
                last = r;
                save.setEnabled(true);
                result.setText(html(r, false));
                result.setCaretPosition(0);
            });
        }, "diagnosis");
        t.setDaemon(true);
        t.start();
    }

    /** 產生報告 HTML（standalone=true 時為可獨立開啟的檔案）。 */
    static String html(Diagnosis.Report r, boolean standalone) {
        String text = Theme.hex(Theme.TEXT), muted = Theme.hex(Theme.TEXT2);
        StringBuilder sb = new StringBuilder("<html><head><meta charset='utf-8'>");
        if (standalone) sb.append("<title>網路診斷報告</title><style>body{font-family:'Noto Sans TC','Microsoft JhengHei',sans-serif;max-width:860px;margin:40px auto;background:#F5F5F7;color:#1D1D1F;line-height:1.7}table{border-collapse:collapse;width:100%}td,th{padding:6px 10px;border-bottom:1px solid #ddd;text-align:left}</style>");
        sb.append("</head><body style='font-family:").append(Theme.fontFamily).append(";padding:6px;color:").append(text).append("'>");
        sb.append("<h1 style='margin:0'>").append(UiUtil.esc(r.headline)).append("</h1>");
        sb.append("<p style='color:").append(muted).append("'>").append(Util.formatTime(r.time)).append("｜").append(UiUtil.esc(r.connType));
        if (!r.linkSpeed.isEmpty()) sb.append("，連結速度 ").append(r.linkSpeed);
        sb.append("</p>");

        // 路段表
        sb.append("<h3>各路段測試結果</h3><table width='100%' cellpadding='5' cellspacing='0'>");
        sb.append("<tr style='color:").append(muted).append("'><td>路段</td><td>目標</td><td align='right'>平均延遲</td><td align='right'>抖動</td><td align='right'>遺失</td><td>評價</td></tr>");
        for (Diagnosis.Segment s : r.segments) {
            if (!s.tested && s.host.isEmpty()) continue;
            String grade, color;
            if (!s.ok()) { grade = "無回應"; color = Theme.hex(UiUtil.WARN); }
            else if (s.loss >= 2 || s.jitter >= 20) { grade = "不穩定"; color = Theme.hex(UiUtil.BAD); }
            else if (s.loss > 0 || s.jitter >= 8) { grade = "普通"; color = Theme.hex(UiUtil.WARN); }
            else { grade = "良好"; color = Theme.hex(UiUtil.GOOD); }
            sb.append("<tr><td><b>").append(s.name).append("</b><br><span style='color:").append(muted).append(";font-size:90%'>").append(s.desc).append("</span></td>")
                    .append("<td>").append(s.host).append("</td><td align='right'>").append(Util.formatMs(s.avg)).append("</td><td align='right'>")
                    .append(Util.formatMs(s.jitter)).append("</td><td align='right'>").append(s.ok() || s.tested ? String.format("%.1f%%", s.loss) : "-")
                    .append("</td><td style='color:").append(color).append("'><b>").append(grade).append("</b></td></tr>");
        }
        sb.append("</table>");

        if (r.speed != null && r.speed.error == null && !Double.isNaN(r.speed.downMbps)) {
            SpeedTest.Result sp = r.speed;
            sb.append("<h3>頻寬（網速）與滿載延遲</h3><table cellpadding='5'>")
                    .append(String.format("<tr><td>下載</td><td><b>%.1f Mbps</b></td><td>上傳</td><td><b>%.1f Mbps</b></td></tr>", sp.downMbps, sp.upMbps))
                    .append(String.format("<tr><td>閒置延遲</td><td>%s</td><td>下載中延遲</td><td>%s</td></tr>", Util.formatMs(sp.idleLatency), Util.formatMs(sp.loadedDown)))
                    .append(String.format("<tr><td>上傳中延遲</td><td>%s</td><td>Bufferbloat 等級</td><td><b>%s</b></td></tr>", Util.formatMs(sp.loadedUp), sp.bloatGrade()))
                    .append("</table>");
        }

        sb.append("<h3>發現與建議</h3>");
        for (Diagnosis.Finding f : r.findings) {
            String icon, color;
            switch (f.level) {
                case BAD: icon = "●"; color = Theme.hex(UiUtil.BAD); break;
                case WARN: icon = "▲"; color = Theme.hex(UiUtil.WARN); break;
                case GOOD: icon = "●"; color = Theme.hex(UiUtil.GOOD); break;
                default: icon = "○"; color = Theme.hex(UiUtil.INFO);
            }
            sb.append("<p style='margin:10px 0 2px 0'><b style='color:").append(color).append("'>").append(icon).append(" ").append(UiUtil.esc(f.title)).append("</b></p>");
            if (!f.detail.isEmpty()) sb.append("<div style='margin-left:18px;color:").append(muted).append("'>").append(UiUtil.esc(f.detail)).append("</div>");
            if (!f.advice.isEmpty()) sb.append("<div style='margin-left:18px'>建議：").append(UiUtil.esc(f.advice)).append("</div>");
        }
        sb.append("<h3>延遲和頻寬，差在哪？</h3><div>").append(UiUtil.esc(r.explanation)).append("</div>");
        sb.append("<p style='color:").append(muted).append(";font-size:90%'>報告由 ").append(App.NAME).append(" ").append(App.VERSION).append(" 產生</p>");
        return sb.append("</body></html>").toString();
    }

    @Override public void refresh() {}
    @Override public void onShow() { SwingUtilities.invokeLater(() -> sp.setDividerLocation(0.65)); }
}

package netmon;

import java.awt.GraphicsEnvironment;
import java.util.*;

/** 程式進入點。加上 --cli 參數或在沒有圖形介面的環境會以文字模式執行。 */
public final class App {
    public static final String NAME = "NetMonitor 網路監測工具";
    public static final String VERSION = "1.0.0";

    public static void main(String[] args) throws Exception {
        List<String> a = Arrays.asList(args);
        if (a.contains("--cli") || GraphicsEnvironment.isHeadless()) { cli(a); return; }
        Class.forName("netmon.ui.MainFrame").getMethod("launch").invoke(null);
    }

    private static void cli(List<String> args) throws Exception {
        System.out.println(NAME + " " + VERSION + "（文字模式，Ctrl+C 結束）");
        int seconds = 0;
        int idx = args.indexOf("--seconds");
        int limit = idx >= 0 && idx + 1 < args.size() ? Integer.parseInt(args.get(idx + 1)) : Integer.MAX_VALUE;
        AppContext ctx = AppContext.get();
        ctx.start();
        while (seconds < limit) {
            Thread.sleep(2000);
            seconds += 2;
            StringBuilder sb = new StringBuilder();
            sb.append("\n==== ").append(Util.clock()).append(" ====\n");
            sb.append(String.format("下載 %-14s 上傳 %-14s | 本次累計 ↓%s ↑%s | 今日 ↓%s ↑%s%n",
                    Util.formatRate(ctx.rateRx), Util.formatRate(ctx.rateTx), Util.formatBytes(ctx.sessionRx),
                    Util.formatBytes(ctx.sessionTx), Util.formatBytes(ctx.usage.today()[0]), Util.formatBytes(ctx.usage.today()[1])));
            for (PingTarget t : ctx.targets) {
                PingTarget.Stats s = t.stats();
                sb.append(String.format("  %-18s 目前 %-9s 平均 %-9s 抖動 %-9s 遺失 %5.1f%%  MOS %.2f %s%n",
                        t.host, Util.formatMs(t.last), Util.formatMs(s.avg), Util.formatMs(s.jitter), s.lossPct,
                        Double.isNaN(s.mos) ? 0 : s.mos, s.grade()));
            }
            int n = 0;
            for (ConnectionScanner.Conn c : ctx.connections) {
                if (!c.hasRemote() || c.remoteIp.startsWith("127.")) continue;
                GeoService.GeoInfo g = ctx.geo.geo(c.remoteIp);
                String h = ctx.geo.hostname(c.remoteIp);
                sb.append(String.format("  %-4s %-24s %-12s %-14s %s %s%n", c.proto, ConnectionScanner.Conn.addr(c.remoteIp, c.remotePort),
                        c.state, c.process, h == null ? "" : h, g == null ? "" : "[" + g.location() + " | " + g.owner() + "]"));
                if (++n >= 10) break;
            }
            sb.append("封包擷取：").append(ctx.capture.message()).append('\n');
            System.out.print(sb);
        }
        System.exit(0);
    }
}

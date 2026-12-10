package netmon;

import java.util.*;

/** 一個持續探測的目標，保存最近 N 筆樣本並計算延遲、抖動、遺失率、MOS。 */
public class PingTarget {
    public final String host;
    public volatile String method;
    /** 實際探測的位址（例如「閘道」解析後的 IP） */
    public volatile String resolved = "";
    private final int window;
    private final ArrayDeque<Double> samples = new ArrayDeque<>();
    private long sentTotal = 0, lostTotal = 0;
    private double rfcJitter = Double.NaN, lastOk = Double.NaN;
    public volatile double last = Double.NaN;
    /** 給圖表用的完整時間序列 */
    public final RingBuffer history = new RingBuffer(600);

    public PingTarget(String host, String method, int window) {
        this.host = host; this.method = method; this.window = window;
    }

    public synchronized void add(double ms) {
        sentTotal++;
        if (Double.isNaN(ms)) lostTotal++;
        else {
            if (!Double.isNaN(lastOk)) {
                double d = Math.abs(ms - lastOk);
                rfcJitter = Double.isNaN(rfcJitter) ? d : rfcJitter + (d - rfcJitter) / 16.0; // RFC 3550
            }
            lastOk = ms;
        }
        last = ms;
        samples.addLast(ms);
        while (samples.size() > window) samples.removeFirst();
        history.add(ms);
    }

    public static final class Stats {
        public int sent, lost;
        public double min = Double.NaN, avg = Double.NaN, max = Double.NaN, jitter = Double.NaN,
                stddev = Double.NaN, rfcJitter = Double.NaN, lossPct = 0, mos = Double.NaN;
        public long sentTotal, lostTotal;

        public String grade() {
            if (Double.isNaN(mos)) return "-";
            if (mos >= 4.3) return "極佳";
            if (mos >= 4.0) return "良好";
            if (mos >= 3.6) return "普通";
            if (mos >= 3.1) return "差";
            return "很差";
        }
    }

    public synchronized Stats stats() {
        Stats s = new Stats();
        s.sentTotal = sentTotal; s.lostTotal = lostTotal; s.rfcJitter = rfcJitter;
        double sum = 0, sumSq = 0, jSum = 0; int n = 0, jn = 0;
        double prev = Double.NaN;
        for (double v : samples) {
            s.sent++;
            if (Double.isNaN(v)) { s.lost++; prev = Double.NaN; continue; }
            n++; sum += v; sumSq += v * v;
            s.min = Double.isNaN(s.min) ? v : Math.min(s.min, v);
            s.max = Double.isNaN(s.max) ? v : Math.max(s.max, v);
            if (!Double.isNaN(prev)) { jSum += Math.abs(v - prev); jn++; }
            prev = v;
        }
        if (n > 0) {
            s.avg = sum / n;
            s.stddev = Math.sqrt(Math.max(0, sumSq / n - s.avg * s.avg));
        }
        s.jitter = jn > 0 ? jSum / jn : (n > 0 ? 0 : Double.NaN);
        s.lossPct = s.sent == 0 ? 0 : 100.0 * s.lost / s.sent;
        if (n > 0) s.mos = mos(s.avg, s.jitter, s.lossPct);
        return s;
    }

    /** 以簡化 E-model 估算 VoIP 通話品質 MOS（1~4.5）。 */
    public static double mos(double latency, double jitter, double lossPct) {
        double eff = latency + jitter * 2 + 10;
        double r = eff < 160 ? 93.2 - eff / 40 : 93.2 - (eff - 120) / 10;
        r -= lossPct * 2.5;
        if (r < 0) return 1;
        if (r > 100) r = 100;
        return 1 + 0.035 * r + 0.000007 * r * (r - 60) * (100 - r);
    }
}

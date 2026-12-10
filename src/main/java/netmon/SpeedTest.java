package netmon;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * 網速（頻寬）測試 + 滿載延遲（Bufferbloat）測試。使用 Cloudflare 測速伺服器（speed.cloudflare.com）。
 * 重點：頻寬是「水管多粗」，延遲是「水流過去要多久」。滿載延遲顯示「水管塞滿時，延遲會變多糟」。
 */
public class SpeedTest {
    public interface Listener {
        /** phase: idle/download/upload/done；mbps: 目前速度；fraction: 0~1；latency: 目前延遲 */
        void update(String phase, double mbps, double fraction, double latency);
    }

    public static class Result {
        public double downMbps = Double.NaN, upMbps = Double.NaN;
        public double idleLatency = Double.NaN, idleJitter = Double.NaN;
        public double loadedDown = Double.NaN, loadedUp = Double.NaN;
        public double idleLoss, loadedLoss;
        public String server = "speed.cloudflare.com";
        public String error;

        public double bloatMs() {
            double l = Math.max(nz(loadedDown), nz(loadedUp));
            return Double.isNaN(idleLatency) || l == 0 ? Double.NaN : Math.max(0, l - idleLatency);
        }

        private static double nz(double v) { return Double.isNaN(v) ? 0 : v; }

        /** Bufferbloat 等級（參考 Waveform 標準） */
        public String bloatGrade() {
            double b = bloatMs();
            if (Double.isNaN(b)) return "-";
            if (b < 5) return "A+";
            if (b < 30) return "A";
            if (b < 60) return "B";
            if (b < 200) return "C";
            if (b < 400) return "D";
            return "F";
        }
    }

    private static final String DOWN_URL = "https://speed.cloudflare.com/__down?bytes=";
    private static final String UP_URL = "https://speed.cloudflare.com/__up";
    private static final String PING_HOST = "1.1.1.1";

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .version(HttpClient.Version.HTTP_1_1).build();

    public Result run(Listener l, AtomicBoolean cancel, int downSeconds, int upSeconds) {
        Result res = new Result();
        try {
            // 1. 閒置延遲
            List<Double> idle = new ArrayList<>();
            for (int i = 0; i < 12 && !cancel.get(); i++) {
                double ms = Pinger.probe(PING_HOST, "ICMP", 1500);
                idle.add(ms);
                l.update("idle", 0, (i + 1) / 12.0, ms);
                Thread.sleep(150);
            }
            double[] st = stats(idle);
            res.idleLatency = st[0]; res.idleJitter = st[1]; res.idleLoss = st[2];

            if (cancel.get()) return res;
            // 2. 下載
            double[] d = transfer(true, downSeconds, l, cancel);
            res.downMbps = d[0]; res.loadedDown = d[1];
            if (cancel.get()) return res;
            // 3. 上傳
            double[] u = transfer(false, upSeconds, l, cancel);
            res.upMbps = u[0]; res.loadedUp = u[1];
            res.loadedLoss = (d[2] + u[2]) / 2;
            l.update("done", 0, 1, Double.NaN);
        } catch (Exception e) {
            res.error = e.toString();
        }
        return res;
    }

    /** 回傳 {Mbps, 滿載平均延遲, 滿載遺失率} */
    private double[] transfer(boolean download, int seconds, Listener l, AtomicBoolean cancel) throws Exception {
        AtomicLong bytes = new AtomicLong();
        AtomicBoolean stop = new AtomicBoolean(false);
        int streams = download ? 6 : 4;
        ExecutorService pool = Executors.newFixedThreadPool(streams + 1);
        List<Double> loaded = Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < streams; i++) {
            pool.submit(() -> {
                byte[] buf = new byte[64 * 1024];
                while (!stop.get() && !cancel.get()) {
                    try {
                        if (download) {
                            HttpResponse<InputStream> r = http.send(HttpRequest.newBuilder(URI.create(DOWN_URL + 50_000_000))
                                    .timeout(Duration.ofSeconds(seconds + 15)).build(), HttpResponse.BodyHandlers.ofInputStream());
                            try (InputStream in = r.body()) {
                                int n;
                                while (!stop.get() && !cancel.get() && (n = in.read(buf)) > 0) bytes.addAndGet(n);
                            }
                        } else {
                            final int size = 8_000_000;
                            HttpRequest req = HttpRequest.newBuilder(URI.create(UP_URL))
                                    .timeout(Duration.ofSeconds(seconds + 15))
                                    .header("Content-Type", "application/octet-stream")
                                    .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new CountingStream(size, bytes, stop, cancel)))
                                    .build();
                            http.send(req, HttpResponse.BodyHandlers.discarding());
                        }
                    } catch (Exception e) {
                        if (stop.get() || cancel.get()) return null;
                        try { Thread.sleep(300); } catch (InterruptedException ie) { return null; }
                    }
                }
                return null;
            });
        }
        // 同時測量延遲
        pool.submit(() -> {
            while (!stop.get() && !cancel.get()) {
                loaded.add(Pinger.probe(PING_HOST, "ICMP", 2000));
                try { Thread.sleep(250); } catch (InterruptedException e) { return null; }
            }
            return null;
        });

        long start = System.currentTimeMillis();
        long warmup = 2000; // 前 2 秒為 TCP 暖機，不計入
        long measureStartBytes = -1, measureStartTime = 0;
        long prevBytes = 0, prevTime = start;
        double cur = 0;
        while (System.currentTimeMillis() - start < seconds * 1000L + warmup && !cancel.get()) {
            Thread.sleep(250);
            long now = System.currentTimeMillis(), b = bytes.get();
            double inst = (b - prevBytes) * 8 / 1e6 / ((now - prevTime) / 1000.0);
            cur = cur == 0 ? inst : cur * 0.7 + inst * 0.3;
            prevBytes = b; prevTime = now;
            if (measureStartBytes < 0 && now - start >= warmup) { measureStartBytes = b; measureStartTime = now; }
            double lat = loaded.isEmpty() ? Double.NaN : loaded.get(loaded.size() - 1);
            l.update(download ? "download" : "upload", cur, Math.min(1, (now - start) / (double) (seconds * 1000L + warmup)), lat);
        }
        long end = System.currentTimeMillis();
        long total = bytes.get();
        stop.set(true);
        pool.shutdownNow();
        double mbps = measureStartBytes < 0 ? cur : (total - measureStartBytes) * 8 / 1e6 / ((end - measureStartTime) / 1000.0);
        double[] st = stats(new ArrayList<>(loaded));
        return new double[]{mbps, st[0], st[2]};
    }

    /** 回傳 {平均, 抖動, 遺失率%} */
    static double[] stats(List<Double> v) {
        double sum = 0, j = 0, prev = Double.NaN; int n = 0, jn = 0, lost = 0;
        for (double x : v) {
            if (Double.isNaN(x)) { lost++; continue; }
            sum += x; n++;
            if (!Double.isNaN(prev)) { j += Math.abs(x - prev); jn++; }
            prev = x;
        }
        return new double[]{n == 0 ? Double.NaN : sum / n, jn == 0 ? Double.NaN : j / jn, v.isEmpty() ? 0 : 100.0 * lost / v.size()};
    }

    /** 上傳用的資料流，邊送邊計數。 */
    static final class CountingStream extends InputStream {
        private long remaining;
        private final AtomicLong counter;
        private final AtomicBoolean stop, cancel;

        CountingStream(long size, AtomicLong counter, AtomicBoolean stop, AtomicBoolean cancel) {
            remaining = size; this.counter = counter; this.stop = stop; this.cancel = cancel;
        }

        @Override public int read() {
            if (remaining <= 0 || stop.get() || cancel.get()) return -1;
            remaining--; counter.incrementAndGet(); return 'x';
        }

        @Override public int read(byte[] b, int off, int len) {
            if (remaining <= 0 || stop.get() || cancel.get()) return -1;
            int n = (int) Math.min(len, remaining);
            Arrays.fill(b, off, off + n, (byte) 'x');
            remaining -= n;
            counter.addAndGet(n);
            return n;
        }
    }
}

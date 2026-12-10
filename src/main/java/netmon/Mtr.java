package netmon;

import netmon.win.WinNative;

import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/**
 * MTR：持續對路徑上的每一跳送出探測，統計每一跳的延遲與遺失率，找出「從哪裡開始變慢」。
 * Windows 使用 IcmpSendEcho（精準）；其他系統使用 ping 指令搭配 TTL（延遲為估計值）。
 */
public class Mtr {
    public static class Hop {
        public final int ttl;
        public volatile String ip = "";
        public int sent, recv;
        public double last = Double.NaN, best = Double.NaN, worst = Double.NaN, sum, jitterSum;
        public int jitterN;
        public final RingBuffer history = new RingBuffer(300);

        Hop(int ttl) { this.ttl = ttl; }

        synchronized void add(String from, double rtt) {
            sent++;
            if (from != null && !from.isEmpty()) ip = from;
            if (!Double.isNaN(rtt)) {
                if (!Double.isNaN(last)) { jitterSum += Math.abs(rtt - last); jitterN++; }
                recv++; sum += rtt; last = rtt;
                best = Double.isNaN(best) ? rtt : Math.min(best, rtt);
                worst = Double.isNaN(worst) ? rtt : Math.max(worst, rtt);
            } else last = Double.NaN;
            history.add(rtt);
        }

        public synchronized double loss() { return sent == 0 ? 0 : 100.0 * (sent - recv) / sent; }
        public synchronized double avg() { return recv == 0 ? Double.NaN : sum / recv; }
        public synchronized double jitter() { return jitterN == 0 ? Double.NaN : jitterSum / jitterN; }
    }

    public final String target;
    private InetAddress addr;
    private final List<Hop> hops = new CopyOnWriteArrayList<>();
    private volatile int destTtl = -1;
    private volatile boolean running;
    private volatile String error = "";
    private final int maxHops;
    private final ExecutorService pool = Executors.newFixedThreadPool(16, r -> { Thread t = new Thread(r, "mtr"); t.setDaemon(true); return t; });

    public Mtr(String target, int maxHops) { this.target = target; this.maxHops = maxHops; }

    public List<Hop> hops() { return hops; }
    public String error() { return error; }
    public boolean isRunning() { return running; }
    public int destinationTtl() { return destTtl; }
    public boolean preciseMode() { return WinNative.available(); }

    public void start() {
        running = true;
        Thread t = new Thread(this::loop, "mtr-loop");
        t.setDaemon(true);
        t.start();
    }

    public void stop() { running = false; pool.shutdownNow(); }

    /** 單輪：回傳是否到達目的地。供診斷使用（同步）。 */
    public boolean runRounds(int rounds) {
        try { addr = InetAddress.getByName(target); } catch (Exception e) { error = "無法解析主機：" + target; return false; }
        for (int i = 0; i < rounds; i++) round();
        return destTtl > 0;
    }

    private void loop() {
        try { addr = InetAddress.getByName(target); } catch (Exception e) { error = "無法解析主機：" + target; running = false; return; }
        while (running) {
            long t0 = System.currentTimeMillis();
            round();
            long wait = 1000 - (System.currentTimeMillis() - t0);
            if (wait > 0) { try { Thread.sleep(wait); } catch (InterruptedException e) { return; } }
        }
    }

    private void round() {
        int limit = destTtl > 0 ? destTtl : maxHops;
        while (hops.size() < limit) hops.add(new Hop(hops.size() + 1));
        List<Future<?>> fs = new ArrayList<>();
        for (int ttl = 1; ttl <= limit; ttl++) {
            final int t = ttl;
            fs.add(pool.submit(() -> probe(t)));
        }
        for (Future<?> f : fs) { try { f.get(5, TimeUnit.SECONDS); } catch (Exception ignored) {} }
        // 到達目的地後，裁掉多餘的跳數
        if (destTtl > 0) while (hops.size() > destTtl) hops.remove(hops.size() - 1);
    }

    private void probe(int ttl) {
        Hop h = hops.get(ttl - 1);
        if (WinNative.available()) {
            WinNative.EchoResult r = WinNative.icmpEcho(addr, ttl, 1500);
            if (r != null) {
                if (r.reached()) { if (destTtl < 0 || ttl < destTtl) destTtl = ttl; }
                h.add(r.from, r.gotReply() ? r.rtt : Double.NaN);
                return;
            }
        }
        // 指令模式
        String[] cmd;
        String host = addr.getHostAddress();
        if (Util.isWindows()) cmd = new String[]{"ping", "-n", "1", "-w", "1500", "-i", String.valueOf(ttl), host};
        else if (Util.isMac()) cmd = new String[]{"ping", "-c", "1", "-W", "1500", "-m", String.valueOf(ttl), host};
        else cmd = new String[]{"ping", "-c", "1", "-W", "2", "-t", String.valueOf(ttl), host};
        long t0 = System.nanoTime();
        List<String> out = Util.run(4000, cmd);
        double wall = (System.nanoTime() - t0) / 1e6;
        Pattern ipP = Pattern.compile("(\\d{1,3}(?:\\.\\d{1,3}){3})");
        Pattern timeP = Pattern.compile("[=<]\\s*([0-9.]+)\\s*ms");
        for (String line : out) {
            String l = line.toLowerCase(Locale.ROOT);
            boolean exceeded = l.contains("exceeded") || l.contains("ttl expired") || l.contains("過期") || l.contains("过期");
            boolean reply = l.contains("bytes from") || (l.contains("ttl=") && !exceeded);
            if (exceeded || reply) {
                Matcher m = ipP.matcher(line.replace(host + ":", host + " "));
                String from = "";
                if (exceeded) {
                    Matcher fm = Pattern.compile("(?i)(?:from|自)\\s*(\\d{1,3}(?:\\.\\d{1,3}){3})").matcher(line);
                    if (fm.find()) from = fm.group(1); else if (m.find()) from = m.group(1);
                } else if (m.find()) from = m.group(1);
                double rtt = wall * 0.8; // 估計值（含程序啟動時間）
                Matcher tm = timeP.matcher(line);
                if (tm.find()) rtt = Double.parseDouble(tm.group(1));
                if (reply) { if (destTtl < 0 || ttl < destTtl) destTtl = ttl; }
                h.add(from, rtt);
                return;
            }
        }
        h.add(null, Double.NaN);
    }
}

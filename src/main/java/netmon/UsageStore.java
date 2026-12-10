package netmon;

import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** 以「每小時」為單位持久化上傳/下載用量，可彙總成每日、每月。存於 ~/.netmonitor/usage.tsv */
public class UsageStore {
    private final File file = new File(Util.dataDir(), "usage.tsv");
    private final TreeMap<String, long[]> hourly = new TreeMap<>();
    private final SimpleDateFormat hourFmt = new SimpleDateFormat("yyyy-MM-dd HH");
    private boolean dirty = false;

    public UsageStore() {
        load();
        Runtime.getRuntime().addShutdownHook(new Thread(this::save));
    }

    public synchronized void add(long rx, long tx) {
        if (rx <= 0 && tx <= 0) return;
        String key = hourFmt.format(new Date());
        long[] v = hourly.computeIfAbsent(key, k -> new long[2]);
        v[0] += rx; v[1] += tx;
        dirty = true;
    }

    /** 依前綴長度彙總：13=小時、10=日、7=月、4=年 */
    public synchronized LinkedHashMap<String, long[]> aggregate(int keyLen, int lastN) {
        TreeMap<String, long[]> agg = new TreeMap<>();
        for (Map.Entry<String, long[]> e : hourly.entrySet()) {
            String k = e.getKey().substring(0, Math.min(keyLen, e.getKey().length()));
            long[] v = agg.computeIfAbsent(k, x -> new long[2]);
            v[0] += e.getValue()[0]; v[1] += e.getValue()[1];
        }
        // 補上沒有資料的時段（小時/日），讓圖表連續
        if (keyLen == 13 || keyLen == 10) {
            Calendar c = Calendar.getInstance();
            SimpleDateFormat f = new SimpleDateFormat(keyLen == 13 ? "yyyy-MM-dd HH" : "yyyy-MM-dd");
            for (int i = 0; i < lastN; i++) {
                agg.putIfAbsent(f.format(c.getTime()), new long[2]);
                c.add(keyLen == 13 ? Calendar.HOUR_OF_DAY : Calendar.DAY_OF_MONTH, -1);
            }
        }
        List<String> keys = new ArrayList<>(agg.keySet());
        LinkedHashMap<String, long[]> out = new LinkedHashMap<>();
        for (int i = Math.max(0, keys.size() - lastN); i < keys.size(); i++) out.put(keys.get(i), agg.get(keys.get(i)));
        return out;
    }

    public synchronized long[] sumSince(String keyPrefixInclusive) {
        long[] s = new long[2];
        for (Map.Entry<String, long[]> e : hourly.tailMap(keyPrefixInclusive, true).entrySet()) {
            s[0] += e.getValue()[0]; s[1] += e.getValue()[1];
        }
        return s;
    }

    public synchronized long[] today() {
        return sumSince(new SimpleDateFormat("yyyy-MM-dd").format(new Date()));
    }

    public synchronized long[] thisMonth() {
        return sumSince(new SimpleDateFormat("yyyy-MM").format(new Date()));
    }

    private void load() {
        if (!file.exists()) return;
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] f = line.split("\t");
                if (f.length < 3) continue;
                try { hourly.put(f[0], new long[]{Long.parseLong(f[1]), Long.parseLong(f[2])}); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
    }

    public synchronized void save() {
        if (!dirty) return;
        try (PrintWriter pw = new PrintWriter(new FileWriter(file))) {
            for (Map.Entry<String, long[]> e : hourly.entrySet())
                pw.println(e.getKey() + "\t" + e.getValue()[0] + "\t" + e.getValue()[1]);
            dirty = false;
        } catch (Exception ignored) {}
    }

    public synchronized void clear() { hourly.clear(); dirty = true; save(); }
}

package netmon;

/** 固定容量環形緩衝，供圖表使用（執行緒安全）。 */
public class RingBuffer {
    private final double[] data;
    private int start = 0, size = 0;

    public RingBuffer(int capacity) { data = new double[capacity]; }

    public synchronized void add(double v) {
        if (size < data.length) data[(start + size++) % data.length] = v;
        else { data[start] = v; start = (start + 1) % data.length; }
    }

    public synchronized double[] snapshot() {
        double[] out = new double[size];
        for (int i = 0; i < size; i++) out[i] = data[(start + i) % data.length];
        return out;
    }

    public int capacity() { return data.length; }
    public synchronized void clear() { start = 0; size = 0; }
}

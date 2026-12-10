package netmon;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class PacketCaptureTest {

    /** 建立 Ethernet + IPv4 + UDP 封包 */
    static byte[] udp(String src, int sp, String dst, int dp) {
        byte[] p = new byte[14 + 20 + 8];
        p[12] = 0x08; p[13] = 0x00;
        p[14] = 0x45; p[14 + 9] = 17;
        int o = 14 + 12;
        for (String part : src.split("\\.")) p[o++] = (byte) Integer.parseInt(part);
        for (String part : dst.split("\\.")) p[o++] = (byte) Integer.parseInt(part);
        p[34] = (byte) (sp >> 8); p[35] = (byte) sp; p[36] = (byte) (dp >> 8); p[37] = (byte) dp;
        return p;
    }

    @Test
    void attributesTrafficToProcessAndRemote() {
        PacketCapture c = new PacketCapture();
        c.setLocalIps(new HashSet<>(List.of("192.168.1.10")));
        c.updatePortOwners(List.of(new ConnectionScanner.Conn("UDP", "0.0.0.0", 50000, "*", 0, "", 42, "game.exe")));
        c.handle(udp("192.168.1.10", 50000, "203.0.113.9", 27015), 120, 1); // 上傳
        c.handle(udp("203.0.113.9", 27015, "192.168.1.10", 50000), 200, 1); // 下載
        c.handle(udp("203.0.113.9", 27015, "192.168.1.10", 50000), 200, 1);
        c.handle(udp("192.168.1.20", 1, "192.168.1.30", 2), 999, 1);        // 非本機流量 → 忽略

        PacketCapture.Counter pc = c.byPid.get(42);
        assertNotNull(pc);
        assertEquals(120, pc.tx.sum());
        assertEquals(400, pc.rx.sum());
        assertEquals(520, c.byRemote.get("203.0.113.9").rx.sum() + c.byRemote.get("203.0.113.9").tx.sum());
        PacketCapture.Endpoint e = c.byEndpoint.values().iterator().next();
        assertEquals("UDP", e.proto);
        assertEquals(27015, e.port);
        assertEquals(42, e.pid);
        assertEquals(1, c.byEndpoint.size());
        c.tick(1.0);
        assertEquals(400, pc.rateRx);
    }

    @Test
    void vlanAndUnknownProcess() {
        PacketCapture c = new PacketCapture();
        c.setLocalIps(new HashSet<>(List.of("10.0.0.2")));
        byte[] base = udp("10.0.0.2", 1234, "8.8.8.8", 53);
        byte[] vlan = new byte[base.length + 4];
        System.arraycopy(base, 0, vlan, 0, 12);
        vlan[12] = (byte) 0x81; vlan[13] = 0x00; vlan[16] = 0x08; vlan[17] = 0x00;
        System.arraycopy(base, 14, vlan, 18, base.length - 14);
        c.handle(vlan, 80, 1);
        assertEquals(80, c.byPid.get(-1).tx.sum());
    }
}

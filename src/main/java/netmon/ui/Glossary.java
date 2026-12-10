package netmon.ui;

/** 各項數值的白話說明（顯示在 ⓘ 提示中）。 */
public final class Glossary {
    private Glossary() {}

    public static final String BANDWIDTH = "<b>頻寬 / 網速（Bandwidth）</b><br>每秒最多能傳多少資料，像是<b>水管有多粗</b>或<b>高速公路有幾線道</b>。"
            + "<br>影響：下載速度、影片畫質。<br><b>不影響</b>：遊戲的 ping 值。線上遊戲每秒只用約 0.1~1 Mbps。";
    public static final String THROUGHPUT = "<b>目前流量</b><br>這台電腦「現在」實際正在使用的上傳 / 下載速度，不是你的網速上限。"
            + "<br>單位：B/s 是每秒位元組；Mbps 是每秒百萬位元（1 MB/s ≈ 8 Mbps）。";
    public static final String LATENCY = "<b>延遲（Latency / Ping）</b><br>封包從你的電腦到對方再回來所需的時間（毫秒）。像是<b>車子從 A 開到 B 再回來要多久</b>——跟路有幾線道無關。"
            + "<br>決定因素：<b>距離</b>、路線、家裡網路是否穩定、網路是否塞車。"
            + "<br>參考：&lt;30 極佳｜30~60 良好｜60~100 可接受｜&gt;100 競技遊戲有感";
    public static final String JITTER = "<b>抖動（Jitter）</b><br>延遲「忽快忽慢」的程度。例如延遲一下 20ms、一下 120ms，抖動就很大。"
            + "<br>抖動大會造成遊戲角色<b>瞬移、卡頓</b>、語音斷斷續續。常見原因：Wi-Fi 干擾、網路塞車。"
            + "<br>參考：&lt;5 極佳｜5~15 尚可｜&gt;30 明顯卡頓";
    public static final String LOSS = "<b>封包遺失（Packet Loss）</b><br>送出去卻沒有回來的封包比例。遺失的資料必須重送或直接跳過，"
            + "造成遊戲<b>瞬移、技能沒放出去、斷線</b>。<br>參考：0% 理想｜&lt;1% 尚可｜&gt;2% 明顯有問題";
    public static final String MOS = "<b>MOS 通話品質分數</b><br>依延遲、抖動、遺失，以 ITU-T E-model 簡化公式估算的語音/即時通訊品質，1（很差）~ 4.5（極佳）。"
            + "<br>對線上遊戲也很有參考價值。";
    public static final String BUFFERBLOAT = "<b>Bufferbloat（滿載延遲）</b><br>當網路被大量下載/上傳塞滿時，路由器的緩衝區排滿封包，"
            + "你的遊戲封包也要跟著排隊，延遲就暴增。<br>這是「家人在看影片，我打遊戲就卡」的真正原因。<br>解法：路由器開啟 SQM / QoS，而不是單純升級網速。";
    public static final String GATEWAY = "<b>預設閘道</b><br>通常就是你家的路由器（Wi-Fi 分享器）。到它的延遲只反映<b>家裡網路</b>的品質。"
            + "<br>有線應 &lt;2ms、Wi-Fi 通常 2~10ms，若很高或不穩定，問題在家裡而不是網路業者。";
    public static final String MTR = "<b>MTR（連續路由追蹤）</b><br>持續測量封包經過的<b>每一站</b>的延遲與遺失，找出從哪一站開始變慢。"
            + "<br>判讀：若某站開始延遲變高，<b>而且之後每一站都一樣高</b>，問題就在那一站附近。"
            + "<br>若只有中間某站遺失、後面卻正常，通常只是該路由器降低了 ping 回應的優先順序，可以忽略。";
    public static final String CAPTURE = "<b>封包擷取（Npcap）</b><br>要知道「每個程式」各用了多少流量，需要擷取封包標頭來統計。"
            + "<br>本程式<b>只讀取封包標頭</b>（位址與連接埠），不讀取內容。<br>Windows 需要先安裝免費的 Npcap（npcap.com）。";
    public static final String GEO = "<b>位置與 ISP</b><br>根據 IP 位址查詢的大約位置與所屬網路業者（使用 ip-api.com）。"
            + "<br>雲端服務（Google、Cloudflare、AWS）的 IP 位置可能只代表公司註冊地，僅供參考。";
}

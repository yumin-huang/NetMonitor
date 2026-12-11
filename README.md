# NetMonitor 網路監測工具

一個給一般人也看得懂的 Windows 網路監測軟體：即時流量、每個程式用了多少網路、連到哪些主機（是誰、在哪裡）、延遲／抖動／掉包，還有一鍵診斷「遊戲為什麼卡」。

> **網速快 ≠ 不卡。**
> 遊戲卡頓通常是**延遲（latency）**、**抖動（jitter）** 或**掉包（packet loss）** 的問題，跟**頻寬（bandwidth）** 幾乎沒關係。一場線上遊戲每秒只用不到 0.1 Mbps，升級到 1000 Mbps 也不會讓 180 ms 的延遲變低。NetMonitor 會幫你找出卡頓真正的原因。

## 畫面

| 淺色 | 深色 |
|---|---|
| ![總覽](docs/screenshots/overview-light.png) | ![診斷](docs/screenshots/diag-dark.png) |

## 功能

| 頁面 | 內容 |
|---|---|
| 總覽 | 即時上傳／下載、延遲、掉包、連線方式、公開 IP 與 ISP、目前最耗網路的程式 |
| 流量 | 每張網卡的速率曲線、累計量、錯誤與丟棄封包 |
| 用量 | 以小時／日／月統計的用量紀錄 |
| 程式 | 每個程式的即時速率與累計流量（需要 Npcap） |
| 連線 | 所有 TCP/UDP 連線：程式、遠端主機名稱、國家城市、ISP、服務；右鍵可 Ping、路由追蹤、查地圖 |
| 品質 | 多目標持續 Ping：延遲、抖動（RFC 3550）、掉包、MOS 通話品質分數 |
| 遊戲 | 自動偵測遊戲伺服器，顯示延遲、抖動、逐跳路由分析，並說明「這跟頻寬無關」 |
| 診斷 | 分段檢查 ①家裡網路 ②ISP ③網際網路 ④遊戲伺服器，用白話告訴你問題在哪 |
| 區網 | 掃描區域網路裝置（IP、MAC、製造商、開放埠） |
| 工具 | 網速測試（含 Bufferbloat 評等）、DNS 查詢、IP 查詢、連接埠檢查、HTTP 計時、MTR |
| 小學堂 | 用動畫解釋延遲與頻寬的差別 |

其他：深色／淺色主題、系統匣常駐、延遲／掉包超標時提醒、表格可複製及匯出 CSV。

## 安裝

### 方法一：安裝程式（建議）
到 [Releases](../../releases) 下載 `NetMonitor-x.y.z-windows.msi`。安裝程式已內含 Java，不需要另外安裝。

也可以下載 `windows-portable.zip`，解壓縮後執行 `NetMonitor.exe`。

### 方法二：JAR
需要 [Java 17 以上](https://adoptium.net)：

```
java -jar NetMonitor.jar
```

### 選用：Npcap
「程式流量」頁與遊戲伺服器偵測需要 [Npcap](https://npcap.com/#download)。照預設選項安裝即可；若勾選了 *"Restrict Npcap driver's access to Administrators only"*，就必須以系統管理員身分執行 NetMonitor 才能擷取。

沒有 Npcap 時，其他功能都能正常使用。

## 隱私

NetMonitor 不收集、不上傳任何使用資料。以下功能會連到第三方服務，可在「設定」中關閉線上查詢：

- **IP 位置查詢**：把遠端主機 IP 傳到 ip-api.com 查詢國家、城市、ISP（不會傳送你的流量內容）
- **網速測試**：使用 Cloudflare 的測速伺服器
- **區網掃描**：把裝置 MAC 位址的前半段傳到 macvendors.com 查詢製造商

所有紀錄（用量、主機清單、設定）都只存在本機 `%USERPROFILE%\.netmonitor\`。

封包擷取只讀取封包標頭（IP 與連接埠）來計算流量，**不會讀取或儲存封包內容**。

## 常見問題

**Q：我的網速 500 Mbps，為什麼遊戲還是 lag？**
頻寬是「水管多粗」，延遲是「水從出發到抵達要多久」。遊戲每次只送很小的封包，水管再粗也不會更快抵達。到「診斷」頁跑一次，它會告訴你延遲是卡在家裡 Wi-Fi、ISP 還是到伺服器的距離。

**Q：延遲多少算正常？**
同國家的遊戲伺服器通常 5–40 ms；台灣到日本約 30–50 ms；到美西約 130–180 ms。距離造成的延遲是物理限制（光在光纖中每 1000 公里來回約 10 ms），任何網路方案都無法消除。

**Q：抖動是什麼？**
延遲忽高忽低的程度。延遲穩定 60 ms 通常比 20～150 ms 跳動玩起來順。

**Q：測速時延遲暴增？**
這叫 Bufferbloat：有人在下載或上傳時路由器排隊太久。工具頁的網速測試會給評等，改善方式是開啟路由器的 SQM／QoS 功能。

## 從原始碼建置

需要 JDK 17+ 與 Maven：

```
mvn package
```

產出 `target/NetMonitor.jar`。在 Windows 上執行 `build-windows.bat` 可產生免安裝版（`build-windows.bat msi` 產生安裝程式，需 WiX Toolset 3）。

修改 `pom.xml` 的版本號並推送到 main 後，GitHub Actions 會自動建置 jar、安裝程式與免安裝版，並發布成新的 Release（例如 `v1.0.1`）。

## 授權

[MIT](LICENSE)。第三方元件見 [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md)。

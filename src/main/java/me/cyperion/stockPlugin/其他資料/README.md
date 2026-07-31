# TWStockDisplay

一個讓你在 Minecraft 世界裡即時查看台股報價的 Paper/Spigot 插件。

資料來源是台灣證券交易所（TWSE）公開的即時行情查詢介面，插件會定時抓取，
並且可以生成一塊 3x2 的黑色玻璃「電子看板」，用 TextDisplay 把股票資訊顯示在上面，
股票觸及漲停/跌停時看板還會自動變色。

---

## 功能特色

- **即時查詢**：用指令查詢任何一檔台股（上市/上櫃皆可）的即時價格
- **世界內看板**：生成一塊 3x2 的玻璃螢幕，即時顯示股票名稱、成交價、漲跌幅、成交量
- **漲跌停變色**：股票觸及漲停時看板變紅色，跌停時變綠色，平常是黑色玻璃
- **動態管理**：用指令新增/移除追蹤股票、新增/移除看板，不用重開伺服器
- **重開伺服器不消失**：看板實體會存檔，重啟後會自動找回來繼續更新，不會重複生成

---

## 環境需求

| 項目 | 版本 |
|---|---|
| 伺服器核心 | Paper（或相容的 Spigot 分支）1.20.4 以上 |
| Java | 17 以上 |
| Minecraft 版本 | 1.20.4+（需要支援 TextDisplay / BlockDisplay 實體） |

> BlockDisplay / TextDisplay 是 Minecraft 1.19.4 之後才有的實體，太舊的伺服器版本無法使用這個插件。

---

## 安裝方式

1. 用 Maven 編譯專案：

   ```bash
   mvn package
   ```

   編譯完成後會在 `target/` 資料夾產生 `twstock-plugin-1.0.0.jar`。

2. 把 jar 檔複製到伺服器的 `plugins/` 資料夾。
3. 啟動（或重啟）伺服器，插件會自動在 `plugins/TWStockDisplay/` 底下產生 `config.yml`。
4. 依照下方「設定檔說明」調整 `config.yml`，改完用 `/stock reload` 套用，不用重開伺服器。

---

## 設定檔說明（config.yml）

```yaml
# 多久抓一次最新股價（單位：秒），建議不要低於 15 秒
update-interval-seconds: 30

# 要追蹤的股票，格式為「市場前綴_代號」
#   tse = 上市（台灣證券交易所）
#   otc = 上櫃（證券櫃買中心）
tracked-stocks:
  - "tse_2330"   # 台積電
  - "tse_2317"   # 鴻海
  - "tse_2454"   # 聯發科
  - "otc_6180"   # 示範上櫃股票

# TWSE 即時報價 API 相關設定，一般不需要更動
api:
  base-url: "https://mis.twse.com.tw/stock/api/getStockInfo.jsp"
  timeout-ms: 5000

# 世界中的股票顯示看板設定
displays:
  - id: "screen1"        # 這個看板的自訂名稱，用來管理/刪除
    stock: "tse_2330"     # 這個看板要顯示哪一檔股票（會自動加進 tracked-stocks，不用重複填）
    world: "world"        # 看板所在的世界名稱
    x: 100                # 看板「左下角」座標（面向看板正面時最左下角那一格）
    y: 65
    z: 200
    facing: "north"       # 看板正面朝向：north / south / east / west（或 北/南/東/西）
```

---

## 看板怎麼放？

看板固定是 **3 格寬 x 2 格高**，由插件自動生成一塊會拉伸的黑色玻璃 BlockDisplay 作為螢幕本體
（玻璃實際會比 3x2 多長出一圈 0.1 格的邊框，變成 3.2 x 2.2，看起來比較有「螢幕外框」的感覺），
不需要你自己疊玻璃方塊，插件會自己生成。

放置步驟：

1. 想好要在哪一面牆上放看板，決定看板的**正面要朝向哪個方位**（north/south/east/west）。
2. 站到那個位置，用 F3 debug 畫面或座標軸確認「看板正面朝向那個方位時，最左下角那一格」的座標，
   填到 `displays` 設定裡的 `x/y/z`。
   - 「左下角」是指**站在看板正面看過去**時的左下角，不是世界座標絕對意義上的最小值角落。
3. 填好 `facing` 後存檔，執行 `/stock reload`，看板跟三排文字就會自動生成在該位置。
4. 如果座標或方位填錯想重來，先 `/stock screen remove <id>`，改好設定再 `/stock reload`。

看板生成後分成三排文字：

| 位置 | 內容 | 範例 |
|---|---|---|
| 上排 | 股票名稱 + 代號 | 台積電 (2330) |
| 中排 | 目前成交價（字最大） | 600.00 |
| 下排 | 漲跌金額、漲跌幅、成交量（兩行） | ▲2.00 (0.33%) / 量: 12345 張 |

玻璃顏色：

| 狀態 | 顏色 |
|---|---|
| 平常 | 黑色玻璃 |
| 漲停 | 紅色玻璃（台股慣例：漲=紅） |
| 跌停 | 綠色玻璃（台股慣例：跌=綠） |

---

## 指令一覽

| 指令 | 說明 | 權限 |
|---|---|---|
| `/stock <代號>` | 查詢單一股票即時價格 | `twstock.use` |
| `/stock list` | 列出目前追蹤中的所有股票與最新價格 | `twstock.use` |
| `/stock add <代號>` | 新增追蹤股票（會立即抓一次資料） | `twstock.admin` |
| `/stock remove <代號>` | 移除追蹤股票 | `twstock.admin` |
| `/stock reload` | 重新載入 `config.yml` 並套用（含看板設定） | `twstock.admin` |
| `/stock screen list` | 列出目前設定的所有看板（id、股票、座標、朝向） | `twstock.use` |
| `/stock screen remove <id>` | 刪除指定 id 的看板（移除世界中的實體） | `twstock.admin` |

代號輸入規則：可以只打數字（例如 `2330`，預設當成上市 `tse_2330`），
也可以打完整代號（例如 `otc_6180`）。

---

## 權限節點

| 權限 | 說明 | 預設 |
|---|---|---|
| `twstock.use` | 查詢股票、列出清單/看板 | 所有玩家 |
| `twstock.admin` | 新增/移除追蹤股票、reload、刪除看板 | OP |

---

## 疑難排解

**看板生成了但文字一直是「等待資料中...」**
表示還沒抓到第一筆資料，看一下 console 有沒有 `[TWStock]` 開頭的警告訊息；
也可能是網路防火牆擋住了對 `mis.twse.com.tw` 的連線。

**console 出現 `rtcode` 不是 `0000` 的警告**
通常是股票代號打錯，或是該 API 端點需要先取得 cookie 才能查詢
（`StockFetcher.java` 裡有寫對應的 TODO 註解，可以自行加上先取得 cookie 的步驟）。

**看板位置或朝向放錯了**
先 `/stock screen remove <id>` 移除舊的實體，修正 `config.yml` 座標/`facing` 後再 `/stock reload`。

**重開伺服器後看板變成兩份、疊在一起**
理論上不會發生，因為插件會用 scoreboard tag 搜尋既有實體並沿用；如果真的發生，
先用 `/stock screen remove <id>` 清乾淨，再 `/stock reload` 重新生成一次。

---

## 專案結構

```
twstock-plugin/
├── pom.xml
└── src/main/
    ├── java/com/example/twstock/
    │   ├── TWStockPlugin.java        # 主類別：啟動流程、排程、指令註冊
    │   ├── StockFetcher.java         # 打 TWSE API + 解析 JSON
    │   ├── StockManager.java         # 快取管理、追蹤清單、觸發更新
    │   ├── DisplayUpdater.java       # 顯示層介面
    │   ├── NoOpDisplayUpdater.java   # 預設「印到 console」的實作（除錯用）
    │   ├── model/StockData.java      # 股票資料模型（含漲跌停判斷）
    │   ├── display/
    │   │   ├── ScreenFacing.java     # 方位換算（面向 -> 法向量/水平向量）
    │   │   ├── ScreenConfig.java     # 單一看板的設定資料
    │   │   └── TextDisplayUpdater.java  # 看板核心：生成/更新/刪除玻璃面板與文字
    │   └── commands/StockCommand.java   # /stock 指令
    └── resources/
        ├── plugin.yml
        └── config.yml
```

package com.example.twstock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import com.example.twstock.model.StockData;

/**
 * StockFetcher
 * -------------
 * 這個類別是整個插件的「資料抓取核心」，負責：
 *   1. 組出正確的 API 請求網址
 *   2. 用 Java 內建的 HttpClient 發送 HTTP GET 請求（非同步）
 *   3. 把回傳的 JSON 字串解析成 StockData 物件
 *
 * 資料來源說明：
 *   我們使用台灣證券交易所公開的即時行情查詢介面（mis.twse.com.tw），
 *   這是 TWSE 官網本身查詢個股行情時瀏覽器背後呼叫的 API，
 *   格式類似：
 *   https://mis.twse.com.tw/stock/api/getStockInfo.jsp?ex_ch=tse_2330.tw|otc_6180.tw&json=1&delay=0
 *
 *   可以一次帶多檔股票，用「|」分隔，這樣不用每檔股票都各發一次請求，
 *   對伺服器比較友善，也比較快。
 *
 * 重要提醒：
 *   - 這是非官方公開但常見的用法，欄位格式未來有可能會變動，
 *     如果發現抓不到資料，第一件事先檢查回傳的 JSON 結構是否改變。
 *   - 部分情況下這個 API 需要先訪問過 mis.twse.com.tw 網站取得 cookie 才能正常運作，
 *     如果你發現一直抓不到資料（rtcode 不是 "0000"），
 *     可以參考程式碼下方 TODO 註解，加上先取得 cookie 的步驟。
 */
public class StockFetcher {

    private final Logger logger;
    private final String baseUrl;
    private final int timeoutMs;

    /** Java 內建的非同步 HTTP Client，可重複使用，不需要每次都 new 一個新的 */
    private final HttpClient httpClient;

    public StockFetcher(Logger logger, String baseUrl, int timeoutMs) {
        this.logger = logger;
        this.baseUrl = baseUrl;
        this.timeoutMs = timeoutMs;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeoutMs))
                .build();
    }

    /**
     * 一次查詢多檔股票的即時資料。
     *
     * @param fullKeys 股票識別字串清單，例如 ["tse_2330", "otc_6180"]
     * @return CompletableFuture，非同步完成後會包含 Map<完整代號, StockData>
     *         （用 CompletableFuture 是因為網路請求不應該卡住 Minecraft 主執行緒，
     *          呼叫端要記得用非同步的方式呼叫，並在拿到結果後才切回主執行緒更新遊戲內容）
     */
    public CompletableFuture<Map<String, StockData>> fetchStocks(List<String> fullKeys) {
        if (fullKeys == null || fullKeys.isEmpty()) {
            return CompletableFuture.completedFuture(new HashMap<>());
        }

        String url = buildRequestUrl(fullKeys);

        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            // 網址組出來格式有問題（例如含有未跳脫的特殊字元），
            // 記錄下來但不要讓整個非同步排程任務崩潰
            logger.warning("[TWStock] 組出的請求網址格式錯誤: " + url + "（" + e.getMessage() + "）");
            return CompletableFuture.completedFuture(new HashMap<>());
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(Duration.ofMillis(timeoutMs))
                // 帶一個一般瀏覽器的 User-Agent，避免被當成機器人擋掉
                .header("User-Agent", "Mozilla/5.0 (Minecraft-TWStockPlugin)")
                .GET()
                .build();

        // sendAsync 本身就是非同步的，不會卡住呼叫它的執行緒
        return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    if (response.statusCode() != 200) {
                        logger.warning("[TWStock] API 回應狀態碼異常: " + response.statusCode());
                        return new HashMap<String, StockData>();
                    }
                    return parseResponse(response.body());
                })
                .exceptionally(throwable -> {
                    // 網路錯誤、逾時等等都會落到這裡，記錄下來但不要讓整個插件崩潰
                    logger.warning("[TWStock] 抓取股票資料時發生錯誤: " + throwable.getMessage());
                    return new HashMap<>();
                });
    }

    /**
     * 組出完整的請求網址。
     * ex_ch 參數格式範例："tse_2330.tw|otc_6180.tw"
     *
     * 注意：Java 的 java.net.URI 認為查詢字串裡的「|」是不合法字元
     * （即使瀏覽器或一般 HTTP 客戶端大多能接受），會直接丟 URISyntaxException，
     * 所以這裡要手動把「|」跳脫成百分比編碼 "%7C"，伺服器端收到後解讀效果是一樣的。
     */
    private String buildRequestUrl(List<String> fullKeys) {
        StringBuilder exCh = new StringBuilder();
        for (int i = 0; i < fullKeys.size(); i++) {
            if (i > 0) {
                exCh.append("%7C"); // 就是「|」的 URL 編碼
            }
            // fullKeys 裡面存的格式是 "tse_2330"，API 要求後面要加 ".tw"
            exCh.append(fullKeys.get(i)).append(".tw");
        }

        // json=1 代表要求回傳 JSON 格式；delay=0 代表不要延遲（盡量拿最新資料）
        return baseUrl + "?ex_ch=" + exCh + "&json=1&delay=0&_=" + System.currentTimeMillis();
    }

    /**
     * 解析 API 回傳的 JSON 字串。
     *
     * 回傳的 JSON 大致長這樣：
     * {
     *   "rtcode": "0000",
     *   "msgArray": [
     *     {
     *       "c": "2330",      // 股票代號
     *       "n": "台積電",     // 股票簡稱
     *       "z": "600.00",    // 目前成交價，若當下無成交會是 "-"
     *       "y": "595.00",    // 昨收價
     *       "o": "596.00",    // 開盤價
     *       "h": "601.00",    // 最高價
     *       "l": "594.00",    // 最低價
     *       "v": "12345",     // 累積成交量（張）
     *       "tlong": "1690000000000" // 資料時間戳記 (毫秒)
     *     },
     *     ...
     *   ]
     * }
     */
    private Map<String, StockData> parseResponse(String jsonBody) {
        Map<String, StockData> result = new HashMap<>();

        JsonElement root = JsonParser.parseString(jsonBody);
        if (!root.isJsonObject()) {
            logger.warning("[TWStock] API 回傳格式不是預期的 JSON object");
            return result;
        }

        JsonObject rootObj = root.getAsJsonObject();

        // rtcode 是 TWSE API 的狀態碼，"0000" 代表正常
        String rtcode = rootObj.has("rtcode") ? rootObj.get("rtcode").getAsString() : "";
        if (!"0000".equals(rtcode)) {
            logger.warning("[TWStock] API 回傳異常狀態碼 rtcode=" + rtcode
                    + "（可能是股票代號錯誤，或需要先取得 cookie，見程式內 TODO 註解）");
            // TODO: 如果長期一直抓不到資料，可以在這裡加上：
            //   先用 GET https://mis.twse.com.tw/stock/index?lang=zh_tw 取得 Session Cookie，
            //   再把 cookie 帶進正式查詢請求的 Header 裡。
        }

        if (!rootObj.has("msgArray")) {
            return result;
        }

        JsonArray msgArray = rootObj.getAsJsonArray("msgArray");

        for (JsonElement el : msgArray) {
            JsonObject obj = el.getAsJsonObject();
            try {
                StockData data = parseSingleStock(obj);
                if (data != null) {
                    result.put(data.getFullKey(), data);
                }
            } catch (Exception e) {
                // 單一檔股票解析失敗，不要影響其他檔的解析結果
                logger.warning("[TWStock] 解析單一股票資料失敗: " + e.getMessage());
            }
        }

        return result;
    }

    /** 把單一檔股票的 JsonObject 轉成 StockData */
    private StockData parseSingleStock(JsonObject obj) {
        String code = getString(obj, "c", "");
        String name = getString(obj, "n", code);

        // 市場別：API 回傳的 "ex" 欄位是 "tse" 或 "otc"
        String market = getString(obj, "ex", "tse");

        double previousClose = getDouble(obj, "y", 0.0);

        // 「z」是目前成交價，如果當下沒有成交（例如剛開盤還沒撮合），
        // 會是 "-"，這種情況我們就退而求其次，用昨收價當作目前價，避免顯示錯誤數字
        double currentPrice = getDouble(obj, "z", previousClose);
        if (currentPrice == 0.0) {
            currentPrice = previousClose;
        }

        double open = getDouble(obj, "o", previousClose);
        double high = getDouble(obj, "h", previousClose);
        double low = getDouble(obj, "l", previousClose);
        long volume = getLong(obj, "v", 0L);
        long timestamp = getLong(obj, "tlong", System.currentTimeMillis());

        // "u" = 漲停價、"w" = 跌停價，TWSE API 通常會直接給，
        // 如果拿不到（例如該檔股票當天沒有漲跌幅限制），就用「昨收 ±10%」自己估算一個備援值
        double limitUp = getDouble(obj, "u", previousClose * 1.1);
        double limitDown = getDouble(obj, "w", previousClose * 0.9);

        return new StockData(market, code, name, currentPrice, previousClose,
                open, high, low, volume, limitUp, limitDown, timestamp);
    }

    // ---------- 以下是幾個小工具方法，安全地從 JsonObject 取值 ----------
    // TWSE API 常常會回傳 "-" 代表無資料，這裡統一做防呆處理，避免整個解析崩潰

    private String getString(JsonObject obj, String key, String defaultValue) {
        if (!obj.has(key) || obj.get(key).isJsonNull()) {
            return defaultValue;
        }
        String value = obj.get(key).getAsString();
        return (value == null || value.isEmpty()) ? defaultValue : value;
    }

    private double getDouble(JsonObject obj, String key, double defaultValue) {
        String raw = getString(obj, key, null);
        if (raw == null || raw.equals("-") || raw.isEmpty()) {
            return defaultValue;
        }
        try {
            return Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private long getLong(JsonObject obj, String key, long defaultValue) {
        String raw = getString(obj, key, null);
        if (raw == null || raw.equals("-") || raw.isEmpty()) {
            return defaultValue;
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /** 插件關閉時呼叫，釋放資源（HttpClient 本身不需要手動 close，但保留這個方法方便未來擴充） */
    public void shutdown() {
        // 目前 java.net.http.HttpClient 沒有需要手動關閉的資源
        // 保留這個方法是為了未來如果換成其他 HTTP 函式庫（例如 OkHttp）時，這裡有地方可以做清理
    }
}

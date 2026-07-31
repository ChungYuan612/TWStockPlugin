package com.example.twstock.model;

/**
 * StockData
 * ----------
 * 這是一個「資料模型（POJO）」，單純用來裝載一檔股票的即時資訊。
 * 沒有任何邏輯，只是把 API 回傳的資料整理成好用的物件，
 * 方便之後不管是指令查詢、還是你要做的顯示功能（記分板/全像圖等）直接拿來用。
 *
 * 這個類別設計成 immutable（不可變）：所有欄位都是 final，
 * 建立後就不能修改，要更新資料時就重新建立一個新的 StockData 物件即可。
 * 這樣在多執行緒環境下（非同步抓資料 + 主執行緒讀取）比較安全，不會有資料被改到一半的問題。
 */
public class StockData {

    /** 市場前綴，例如 "tse" (上市) 或 "otc" (上櫃) */
    private final String market;

    /** 股票代號，例如 "2330" */
    private final String code;

    /** 股票名稱，例如 "台積電" */
    private final String name;

    /** 目前成交價（如果當下沒有成交，可能會是昨收價，詳見 StockFetcher 的解析邏輯） */
    private final double currentPrice;

    /** 昨日收盤價 */
    private final double previousClose;

    /** 今日開盤價 */
    private final double openPrice;

    /** 今日最高價 */
    private final double highPrice;

    /** 今日最低價 */
    private final double lowPrice;

    /** 累積成交量（單位：張） */
    private final long volume;

    /** 漲停價（今日可成交的最高價上限）。TWSE API 有直接提供，找不到時會用 昨收*1.1 當備援估算值 */
    private final double limitUpPrice;

    /** 跌停價（今日可成交的最低價下限）。TWSE API 有直接提供，找不到時會用 昨收*0.9 當備援估算值 */
    private final double limitDownPrice;

    /** 資料的時間戳記（epoch milliseconds），代表這筆資料是什麼時候抓到的 */
    private final long fetchedAtMillis;

    public StockData(String market, String code, String name,
                      double currentPrice, double previousClose,
                      double openPrice, double highPrice, double lowPrice,
                      long volume, double limitUpPrice, double limitDownPrice,
                      long fetchedAtMillis) {
        this.market = market;
        this.code = code;
        this.name = name;
        this.currentPrice = currentPrice;
        this.previousClose = previousClose;
        this.openPrice = openPrice;
        this.highPrice = highPrice;
        this.lowPrice = lowPrice;
        this.volume = volume;
        this.limitUpPrice = limitUpPrice;
        this.limitDownPrice = limitDownPrice;
        this.fetchedAtMillis = fetchedAtMillis;
    }

    public String getMarket() {
        return market;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public double getCurrentPrice() {
        return currentPrice;
    }

    public double getPreviousClose() {
        return previousClose;
    }

    public double getOpenPrice() {
        return openPrice;
    }

    public double getHighPrice() {
        return highPrice;
    }

    public double getLowPrice() {
        return lowPrice;
    }

    public long getVolume() {
        return volume;
    }

    public double getLimitUpPrice() {
        return limitUpPrice;
    }

    public double getLimitDownPrice() {
        return limitDownPrice;
    }

    public long getFetchedAtMillis() {
        return fetchedAtMillis;
    }

    /**
     * 判斷目前成交價是否已經觸及漲停。
     * 用一點點誤差範圍（0.005 元）而不是完全相等來比對，避免浮點數運算誤差導致判斷失準。
     */
    public boolean isLimitUp() {
        return limitUpPrice > 0 && currentPrice >= limitUpPrice - 0.005;
    }

    /** 判斷目前成交價是否已經觸及跌停，誤差範圍同 isLimitUp() */
    public boolean isLimitDown() {
        return limitDownPrice > 0 && currentPrice <= limitDownPrice + 0.005;
    }

    /** 漲跌價差（目前價 - 昨收價），正數代表上漲，負數代表下跌 */
    public double getChange() {
        return currentPrice - previousClose;
    }

    /** 漲跌幅百分比 */
    public double getChangePercent() {
        if (previousClose == 0) {
            return 0.0;
        }
        return (getChange() / previousClose) * 100.0;
    }

    /** 這檔股票在 API 查詢時要用的完整識別字串，例如 "tse_2330" */
    public String getFullKey() {
        return market + "_" + code;
    }

    @Override
    public String toString() {
        String limitTag = isLimitUp() ? " [漲停]" : isLimitDown() ? " [跌停]" : "";
        return String.format(
                "%s(%s) 現價=%.2f 昨收=%.2f 漲跌=%.2f(%.2f%%) 開=%.2f 高=%.2f 低=%.2f 量=%d%s",
                name, code, currentPrice, previousClose,
                getChange(), getChangePercent(),
                openPrice, highPrice, lowPrice, volume, limitTag
        );
    }
}

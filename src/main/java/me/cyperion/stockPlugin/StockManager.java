package me.cyperion.stockPlugin;

import me.cyperion.stockPlugin.Model.StockData;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Logger;

/**
 * StockManager
 * -------------
 * 這是整個插件的「中樞」，負責：
 *   1. 保存目前追蹤中的股票清單（可動態新增/移除）
 *   2. 保存最新一次抓到的股票資料快取（給指令查詢、顯示層使用）
 *   3. 呼叫 StockFetcher 去抓資料，抓完之後更新快取，並通知 DisplayUpdater
 *
 * 執行緒安全設計：
 *   - trackedStocks 用 CopyOnWriteArrayList：因為讀取（每次排程抓資料）頻率遠高於寫入（玩家用指令新增/移除），
 *     這種資料結構適合「讀多寫少」的情境，讀取時完全不用加鎖。
 *   - stockCache 用 ConcurrentHashMap：因為可能同時有「背景執行緒在寫入最新資料」
 *     和「玩家指令查詢執行緒在讀取」，需要執行緒安全的 Map。
 */
public class StockManager {

    private final Logger logger;
    private final StockFetcher fetcher;

    /** 目前正在追蹤的股票清單，格式如 "tse_2330" */
    private final List<String> trackedStocks = new CopyOnWriteArrayList<>();

    /** 最新資料快取，key 是完整代號（如 "tse_2330"），value 是該股票的最新資料 */
    private final Map<String, StockData> stockCache = new ConcurrentHashMap<>();

    /** 顯示層，資料每次更新完都會通知它。預設是 NoOpDisplayUpdater，你可以自己換掉 */
    private volatile DisplayUpdater displayUpdater;

    public StockManager(Logger logger, StockFetcher fetcher, DisplayUpdater displayUpdater) {
        this.logger = logger;
        this.fetcher = fetcher;
        this.displayUpdater = displayUpdater;
    }

    /** 讓外部（例如 TWStockPlugin）之後可以替換掉顯示層實作 */
    public void setDisplayUpdater(DisplayUpdater displayUpdater) {
        this.displayUpdater = displayUpdater;
    }

    /** 從設定檔載入要追蹤的股票清單（通常在 onEnable 或 /stock reload 時呼叫） */
    public void loadTrackedStocks(List<String> stocks) {
        trackedStocks.clear();
        if (stocks != null) {
            trackedStocks.addAll(stocks);
        }
        logger.info("[TWStock] 已載入 " + trackedStocks.size() + " 檔追蹤股票");
    }

    /** 取得目前追蹤中的股票清單（回傳複製品，避免外部直接修改內部狀態） */
    public List<String> getTrackedStocks() {
        return List.copyOf(trackedStocks);
    }

    /**
     * 新增一檔股票到追蹤清單。
     * @param fullKey 完整代號，例如 "tse_2330"
     * @return true 代表新增成功；false 代表這檔股票本來就已經在追蹤清單裡了
     */
    public boolean addTrackedStock(String fullKey) {
        if (trackedStocks.contains(fullKey)) {
            return false;
        }
        trackedStocks.add(fullKey);
        return true;
    }

    /**
     * 從追蹤清單移除一檔股票。
     * @return true 代表移除成功；false 代表清單裡本來就沒有這檔股票
     */
    public boolean removeTrackedStock(String fullKey) {
        boolean removed = trackedStocks.remove(fullKey);
        if (removed) {
            stockCache.remove(fullKey);
        }
        return removed;
    }

    /** 從快取取得某一檔股票的最新資料，如果還沒抓到過資料會回傳 null */
    public StockData getStock(String fullKey) {
        return stockCache.get(fullKey);
    }

    /** 取得所有目前快取中的股票資料（給顯示層或 /stock list 使用） */
    public Map<String, StockData> getAllCachedStocks() {
        return Map.copyOf(stockCache);
    }

    /**
     * 觸發一次資料更新。
     * 這個方法本身是非同步的（因為 fetcher.fetchStocks 回傳 CompletableFuture），
     * 呼叫這個方法「不會」卡住呼叫它的執行緒，可以放心從主執行緒排程呼叫。
     *
     * 資料抓完之後：
     *   1. 更新內部快取 stockCache
     *   2. 呼叫 displayUpdater.onStockDataUpdated()，讓顯示層知道要更新畫面了
     */
    public void refreshNow() {
        List<String> keysSnapshot = getTrackedStocks();
        if (keysSnapshot.isEmpty()) {
            return;
        }

        fetcher.fetchStocks(keysSnapshot).thenAccept(newData -> {
            if (newData.isEmpty()) {
                // 這次抓取沒有任何資料（可能整批都失敗了），保留舊快取，不要覆蓋成空的
                logger.warning("[TWStock] 本次更新沒有取得任何資料，保留上一次的快取");
                return;
            }

            stockCache.putAll(newData);

            // 通知顯示層更新畫面
            // 注意：這裡仍然是在非同步執行緒中！
            // DisplayUpdater 的實作者要自己負責切回主執行緒才能操作 Bukkit API
            // （在 DisplayUpdater 介面的註解裡有寫怎麼做）
            DisplayUpdater updater = this.displayUpdater;
            if (updater != null) {
                updater.onStockDataUpdated(getAllCachedStocks());
            }
        });
    }
}

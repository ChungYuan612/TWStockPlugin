package me.cyperion.stockPlugin;

import me.cyperion.stockPlugin.Model.StockData;

import java.util.Map;

/**
 * DisplayUpdater
 * ---------------
 * 這是「顯示層」的介面。整個插件的資料抓取、快取、指令查詢都已經寫好了，
 * 唯獨「怎麼把股價顯示在 Minecraft 世界裡」這件事留給你自己決定要用什麼方式呈現，
 * 所以這裡先定義一個介面，每次資料更新完成後，StockManager 都會呼叫 onStockDataUpdated()。
 *
 * 你可以在這個方法裡面做任何事，例如：
 *   - 更新一個 Scoreboard（記分板）側邊欄
 *   - 更新 DecentHolograms / HolographicDisplays 的全像圖文字
 *   - 更新某幾塊告示牌 (Sign) 上的文字
 *   - 更新 1.19+ 的 Text Display 實體
 *
 * 使用方式：
 *   1. 寫一個新的 class 實作這個介面，例如 ScoreboardDisplayUpdater implements DisplayUpdater
 *   2. 在 TWStockPlugin#onEnable() 裡，把 new ScoreboardDisplayUpdater(...) 傳給 StockManager
 *      （目前預設是用 NoOpDisplayUpdater，代表「什麼都不做」，只會在 console 印 log）
 */
public interface DisplayUpdater {

    /**
     * 每次股票資料更新完成後會被呼叫。
     *
     * 注意執行緒問題：
     *   StockManager 抓資料是在非同步執行緒進行的，
     *   如果你要在這個方法裡面操作 Bukkit API（例如取得 Player、更新 Scoreboard），
     *   一定要記得切回主執行緒，範例：
     *
     *   Bukkit.getScheduler().runTask(plugin, () -> {
     *       // 在這裡安全地操作 Bukkit API
     *   });
     *
     * @param latestData 目前所有追蹤中股票的最新資料，key 是完整代號（例如 "tse_2330"）
     */
    void onStockDataUpdated(Map<String, StockData> latestData);

    /**
     * ============================================
     * TODO: 顯示邏輯請在這裡（或新建的實作類別中）完成
     * ============================================
     *
     * 建議實作步驟：
     *   1. 先決定要用哪種顯示方式（Scoreboard / Hologram / Sign / Text Display...）
     *   2. 在 onStockDataUpdated() 被呼叫時，把 latestData 轉成你要的文字格式
     *      例如：ChatColor.GREEN + "台積電 600.00 ▲2.00 (0.33%)"
     *   3. 如果是 Scoreboard，記得幫每個上線的玩家各自設定一份（或用同一個 Objective 共用）
     *   4. 如果是全像圖 / 告示牌，記得先在世界中決定好要放置的座標
     *   5. 記得處理「還沒有資料」的情況（伺服器剛啟動、還沒抓到第一筆資料時）
     */
}

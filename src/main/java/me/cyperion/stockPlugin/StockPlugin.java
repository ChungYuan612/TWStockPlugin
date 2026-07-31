package me.cyperion.stockPlugin;
import me.cyperion.stockPlugin.Command.StockCommand;
import me.cyperion.stockPlugin.Display.ScreenConfig;
import me.cyperion.stockPlugin.Display.ScreenFacing;
import me.cyperion.stockPlugin.Display.TextDisplayUpdater;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * TWStockPlugin
 * ---------------
 * 插件的主進入點（entry point）。Bukkit/Paper 會在伺服器啟動時建立這個類別的實例，
 * 並呼叫 onEnable()；伺服器關閉或 /reload 時呼叫 onDisable()。
 *
 * 這裡負責把所有元件「組裝」起來：
 *   StockFetcher（負責打 API） -> StockManager（負責快取與排程觸發） -> TextDisplayUpdater（負責把資料畫到世界中的螢幕）
 *   同時註冊 /stock 指令，並啟動一個定時任務，每隔一段時間呼叫 StockManager.refreshNow()。
 */
public class StockPlugin extends JavaPlugin {

    private StockManager stockManager;
    private StockFetcher stockFetcher;
    private TextDisplayUpdater textDisplayUpdater;

    /** 定時抓取資料的排程任務，存起來是為了 onDisable() 時可以取消它 */
    private BukkitTask refreshTask;

    @Override
    public void onEnable() {
        // 1. 儲存預設的 config.yml（如果伺服器資料夾裡還沒有這個檔案的話）
        //    saveDefaultConfig() 只會在檔案不存在時複製一份過去，不會覆蓋使用者已經修改過的設定
        saveDefaultConfig();

        // 2. 讀取設定檔內容，初始化各個元件（StockFetcher / StockManager / TextDisplayUpdater）
        initComponentsFromConfig();

        // 3. 生成/更新世界中的螢幕（一定要在主執行緒呼叫，因為要操作 Bukkit 的實體 API）
        List<ScreenConfig> screens = loadScreenConfigs();
        textDisplayUpdater.loadAndSpawn(screens);

        // 螢幕綁定的股票代號，自動加進追蹤清單，這樣使用者不用在 tracked-stocks 裡重複填一次
        for (ScreenConfig screen : screens) {
            stockManager.addTrackedStock(screen.getStockFullKey());
        }

        // 4. 註冊 /stock 指令，把指令文字綁定到 StockCommand 這個處理器
        StockCommand stockCommand = new StockCommand(this, stockManager, textDisplayUpdater);
        getCommand("stock").setExecutor(stockCommand);
        getCommand("stock").setTabCompleter(stockCommand);

        // 5. 啟動定時排程任務
        startScheduledRefresh();

        getLogger().info("TWStockDisplay 插件已啟動！追蹤中的股票數量: "
                + stockManager.getTrackedStocks().size()
                + "，螢幕數量: " + screens.size());
    }

    @Override
    public void onDisable() {
        // 伺服器關閉時，記得取消排程任務，避免殘留的執行緒繼續嘗試存取已經卸載的插件資源
        if (refreshTask != null) {
            refreshTask.cancel();
        }
        if (stockFetcher != null) {
            stockFetcher.shutdown();
        }
        // 注意：這裡「不」移除世界中的 TextDisplay 實體，因為它們設定了 setPersistent(true)，
        // 目的是要讓螢幕在伺服器重啟後仍然存在、下次啟動時可以直接沿用（見 TextDisplayUpdater 註解）。
        // 如果你想要移除某個螢幕，請用 /stock screen remove <id> 指令。
        getLogger().info("TWStockDisplay 插件已關閉");
    }

    /**
     * 從 config.yml 讀取設定，建立 StockFetcher / StockManager / TextDisplayUpdater。
     * 這個方法同時也是 /stock reload 會呼叫的方法（見 reloadPluginConfig()）。
     */
    private void initComponentsFromConfig() {
        FileConfiguration config = getConfig();

        String baseUrl = config.getString("api.base-url");
        int timeoutMs = config.getInt("api.timeout-ms", 5000);

        stockFetcher = new StockFetcher(getLogger(), baseUrl, timeoutMs);

        if (textDisplayUpdater == null) {
            textDisplayUpdater = new TextDisplayUpdater(this);
        }

        if (stockManager == null) {
            stockManager = new StockManager(getLogger(), stockFetcher, textDisplayUpdater);
        } else {
            stockManager.setDisplayUpdater(textDisplayUpdater);
        }

        List<String> trackedStocks = config.getStringList("tracked-stocks");
        stockManager.loadTrackedStocks(trackedStocks);
    }

    /**
     * 從 config.yml 的 displays 區塊讀取所有螢幕設定。
     * 任何一筆設定格式錯誤（例如 facing 打錯字）都只會跳過那一筆並印出警告，不會讓整個插件掛掉。
     */
    private List<ScreenConfig> loadScreenConfigs() {
        List<ScreenConfig> result = new ArrayList<>();
        List<Map<?, ?>> rawList = getConfig().getMapList("displays");

        for (Map<?, ?> raw : rawList) {
            try {
                String id = String.valueOf(raw.get("id"));
                String stock = String.valueOf(raw.get("stock"));
                String world = String.valueOf(raw.get("world"));
                double x = toDouble(raw.get("x"));
                double y = toDouble(raw.get("y"));
                double z = toDouble(raw.get("z"));
                ScreenFacing facing = ScreenFacing.fromString(String.valueOf(raw.get("facing")));

                result.add(new ScreenConfig(id, normalizeStockKey(stock), world, x, y, z, facing));
            } catch (Exception e) {
                getLogger().warning("[TWStock] displays 設定有一筆格式錯誤，已略過: " + raw + "（原因: " + e.getMessage() + "）");
            }
        }

        return result;
    }

    private double toDouble(Object value) {
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        return Double.parseDouble(String.valueOf(value));
    }

    /** 跟 StockCommand 裡的邏輯一致：純數字代號預設補上 tse_ 前綴 */
    private String normalizeStockKey(String raw) {
        String trimmed = raw.trim().toLowerCase();
        if (trimmed.startsWith("tse_") || trimmed.startsWith("otc_")) {
            return trimmed;
        }
        return "tse_" + trimmed;
    }

    /**
     * 啟動排程任務，每隔 config.yml 設定的秒數就呼叫一次 StockManager.refreshNow()。
     *
     * 重點：這裡用 runTaskTimerAsynchronously，代表這個排程任務本身是在「非同步執行緒」上執行的，
     * 不會佔用 Minecraft 的主執行緒（主執行緒被佔用太久會造成 lag / TPS 下降）。
     * StockManager.refreshNow() 內部呼叫的 HTTP 請求本身也是非同步的，所以這樣完全不會卡住遊戲；
     * 真正需要操作世界中實體（更新 TextDisplay 文字）的部分，TextDisplayUpdater 內部會自己切回主執行緒。
     */
    private void startScheduledRefresh() {
        int intervalSeconds = getConfig().getInt("update-interval-seconds", 30);
        long intervalTicks = intervalSeconds * 20L; // Minecraft 每秒 20 tick

        refreshTask = getServer().getScheduler().runTaskTimerAsynchronously(
                this,
                () -> stockManager.refreshNow(),
                0L,             // 伺服器啟動後立刻執行第一次
                intervalTicks   // 之後每隔 intervalTicks 執行一次
        );
    }

    /**
     * 提供給 /stock reload 指令呼叫，重新載入設定檔並套用。
     */
    public void reloadPluginConfig() {
        reloadConfig(); // Bukkit 內建方法，重新從硬碟讀取 config.yml

        // 取消舊的排程任務，重新用新的 interval 設定啟動一個
        if (refreshTask != null) {
            refreshTask.cancel();
        }

        initComponentsFromConfig();

        // 重新載入螢幕設定並生成/沿用實體
        List<ScreenConfig> screens = loadScreenConfigs();
        textDisplayUpdater.loadAndSpawn(screens);
        for (ScreenConfig screen : screens) {
            stockManager.addTrackedStock(screen.getStockFullKey());
        }

        startScheduledRefresh();
    }

    public StockManager getStockManager() {
        return stockManager;
    }

    public TextDisplayUpdater getTextDisplayUpdater() {
        return textDisplayUpdater;
    }
}


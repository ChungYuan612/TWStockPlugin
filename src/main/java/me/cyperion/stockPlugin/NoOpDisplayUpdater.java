package me.cyperion.stockPlugin;

import me.cyperion.stockPlugin.Model.StockData;

import java.util.Map;
import java.util.logging.Logger;

/**
 * NoOpDisplayUpdater
 * --------------------
 * "No-Op" = No Operation，代表「什麼事都不做」的預設實作。
 *
 * 這個類別存在的目的：
 *   讓插件在你還沒寫好真正的顯示邏輯之前，依然可以正常編譯、正常運作、
 *   而且你可以在 console 看到資料確實有抓到（用來確認資料層沒有問題），
 *   之後你只要寫一個新的 class 實作 DisplayUpdater，
 *   然後在 TWStockPlugin 裡把這個換掉就行了。
 */
public class NoOpDisplayUpdater implements DisplayUpdater {

    private final Logger logger;

    public NoOpDisplayUpdater(Logger logger) {
        this.logger = logger;
    }

    @Override
    public void onStockDataUpdated(Map<String, StockData> latestData) {
        // 只是把資料印到 console，方便你確認資料抓取有沒有正常運作
        logger.info("[TWStock] 股票資料已更新，共 " + latestData.size() + " 檔：");
        for (StockData data : latestData.values()) {
            logger.info("  - " + data.toString());
        }

        // TODO: 把上面這段換成你自己的顯示邏輯（見 DisplayUpdater 介面裡的說明）
    }
}


package me.cyperion.stockPlugin.Display;

import me.cyperion.stockPlugin.DisplayUpdater;
import me.cyperion.stockPlugin.Model.StockData;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * TextDisplayUpdater
 * -------------------
 * DisplayUpdater 介面的實作，負責把股票資料顯示在世界中的 3x2 螢幕上。
 * 這個類別現在同時管理兩種實體：
 *   1. 一塊 BlockDisplay 玻璃面板（螢幕本體）：平常是黑色玻璃，
 *      股票觸及漲停/跌停時會自動變色。
 *   2. 三個 TextDisplay 文字（上/中/下三排），疊在玻璃面板前面顯示文字。
 *
 * ============== 玻璃面板 (BlockDisplay) 的座標與縮放邏輯 ==============
 * 面板用「一塊」BLACK_STAINED_GLASS 做出來，透過 Transformation 的 scale
 * 把它從 1x1x1 的方塊拉伸成一片 3x2 的薄板：
 *   - 寬度(3格)和高度(2格)的那兩個軸縮放到接近實際尺寸
 *   - 「厚度」那個軸（螢幕正面朝南/北時是 Z 軸；朝東/西時是 X 軸，
 *     也就是你說的「把 X 軸縮放到很小」）縮放成一個很小的值，做出扁平的螢幕感
 *
 * 邊框：整片玻璃會比實際 3x2 大一圈（每邊多長出 0.1 格，變成 3.2 x 2.2），
 * 所以生成座標會往「左」和「下」各偏移 0.1 格，好讓多出來的邊框在視覺上是「向外延伸」而不是往內縮。
 *
 * 因為 BlockDisplay 只會從錨點座標往「該軸的正方向」延伸方塊模型，
 * 所以當「螢幕右方向」對應到世界座標的負方向時（例如 facing=north 時，右方向是 -X），
 * 我們沒辦法直接把錨點設在使用者填的角落座標，而是要往回推「渲染寬度」的距離，
 * 讓錨點永遠落在該軸的最小值那一側（詳見 computePanelBounds 內的計算）。
 *
 * ============== 漲跌停變色 ==============
 * StockData.isLimitUp() / isLimitDown() 會拿 TWSE API 給的漲停價/跌停價來判斷。
 * 台股慣例是「漲紅跌綠」，所以這裡：
 *   漲停 -> 紅色玻璃 (RED_STAINED_GLASS)
 *   跌停 -> 綠色玻璃 (GREEN_STAINED_GLASS)
 *   平常 -> 黑色玻璃 (BLACK_STAINED_GLASS)
 * 如果你想要別的顏色，改 updatePanelColor() 裡的 Material 常數即可。
 *
 * ============== 座標系統（延續原本文字的說明）==============
 *   config.yml 裡填的 x/y/z 是螢幕「左下角」的座標（面向螢幕正面時最左下角那格），
 *   facing 是螢幕正面朝向的方位。
 *   我們用 ScreenFacing 算出兩個向量：
 *     - normalVector：螢幕正面朝向（同時也是文字要面對玩家的方向）
 *     - rightVector ：從玩家角度看螢幕時，往右邊移動的方向（用來水平置中文字/計算面板寬度方向）
 *
 * ============== 尋找/避免重複生成 ==============
 *   每個實體生成時都會加上一個 scoreboard tag（例如 "twstock_screen_screen1_panel"），
 *   下次啟動或 reload 時，會先在該座標附近搜尋有沒有相同 tag 的實體，
 *   有的話就直接沿用、更新位置/角度/縮放，而不是每次都重新生成一批新的。
 */
public class TextDisplayUpdater implements DisplayUpdater {

    /** 所有我們生成的實體都會加上這個共用 tag，方便之後做「全部清除」之類的操作 */
    private static final String GLOBAL_TAG = "twstock_display";

    /** 螢幕的實際尺寸（配合你搭好的 3 寬 x 2 高螢幕），如果之後螢幕大小不同，改這裡即可 */
    private static final double SCREEN_WIDTH = 3.0;
    private static final double SCREEN_HEIGHT = 2.0;

    /** 玻璃面板邊框：每邊往外多延伸 0.1 格（3x2 -> 3.2x2.2） */
    private static final double PANEL_BORDER = 0.1;

    /** 玻璃面板的厚度（螢幕正面到背面的距離），越小螢幕看起來越扁平 */
    private static final double PANEL_THICKNESS = 0.05;

    /** 文字往螢幕正面方向推出去一點點，避免跟玻璃面板貼太近產生 z-fighting 閃爍 */
    private static final double TEXT_DEPTH_OFFSET = 0.03;

    /** 三排文字各自的放大倍率：中間的價格字體最大，上排次之，下排資訊較多所以字放小一點 */
    private static final float TOP_SCALE = 1.0f;
    private static final float MID_SCALE = 1.8f;
    private static final float BOTTOM_SCALE = 0.9f;

    /** 平常（未漲跌停）的玻璃顏色 */
    private static final Material COLOR_NORMAL = Material.BLACK_STAINED_GLASS;
    /** 漲停時的玻璃顏色（台股慣例：漲=紅） */
    private static final Material COLOR_LIMIT_UP = Material.RED_STAINED_GLASS;
    /** 跌停時的玻璃顏色（台股慣例：跌=綠） */
    private static final Material COLOR_LIMIT_DOWN = Material.GREEN_STAINED_GLASS;

    private final JavaPlugin plugin;
    private final Logger logger;

    /** 目前所有螢幕的設定，key 是螢幕 id */
    private final Map<String, ScreenConfig> screenConfigs = new HashMap<>();

    /** 每個螢幕目前對應到的實體（玻璃面板 + 三排文字） */
    private final Map<String, ScreenEntities> spawnedScreens = new HashMap<>();

    public TextDisplayUpdater(JavaPlugin plugin) {
        this.plugin = plugin;
        this.logger = plugin.getLogger();
    }

    /**
     * 從設定檔載入所有螢幕設定，並在世界中生成（或沿用既有的）玻璃面板與文字。
     * 這個方法必須在「主執行緒」呼叫，因為生成/搜尋實體都是 Bukkit API。
     */
    public void loadAndSpawn(List<ScreenConfig> configs) {
        screenConfigs.clear();
        for (ScreenConfig cfg : configs) {
            screenConfigs.put(cfg.getId(), cfg);
            setupScreen(cfg);
        }
    }

    /** 取得目前所有螢幕設定（給指令 /stock screen list 使用） */
    public Map<String, ScreenConfig> getScreenConfigs() {
        return Map.copyOf(screenConfigs);
    }

    /**
     * 資料更新時會被 StockManager 呼叫（在非同步執行緒上）。
     * 我們只做「找出哪些螢幕需要更新」的判斷，實際操作實體的部分要切回主執行緒。
     */
    @Override
    public void onStockDataUpdated(Map<String, StockData> latestData) {
        // 這裡仍然在非同步執行緒，所以整段實體操作要包在 runTask 裡切回主執行緒
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (ScreenConfig cfg : screenConfigs.values()) {
                StockData data = latestData.get(cfg.getStockFullKey());
                if (data == null) {
                    // 這檔股票還沒有資料（可能剛加入、還沒抓到第一筆），先跳過
                    continue;
                }
                updateScreenText(cfg, data);
                updatePanelColor(cfg, data);
            }
        });
    }

    /**
     * 刪除指定 id 的螢幕（移除世界中的玻璃面板與三個 TextDisplay 實體）。
     * 這個方法必須在主執行緒呼叫（指令執行時本來就是在主執行緒，所以沒問題）。
     *
     * @return true 代表刪除成功；false 代表找不到這個 id
     */
    public boolean removeScreen(String screenId) {
        ScreenEntities entities = spawnedScreens.remove(screenId);
        screenConfigs.remove(screenId);

        if (entities == null) {
            return false;
        }

        removeIfPresent(entities.panel);
        removeIfPresent(entities.top);
        removeIfPresent(entities.mid);
        removeIfPresent(entities.bottom);
        return true;
    }

    private void removeIfPresent(Entity entity) {
        if (entity != null && !entity.isDead()) {
            entity.remove();
        }
    }

    // ================== 以下是內部實作細節 ==================

    /** 幫單一螢幕設定生成（或沿用）玻璃面板與三排文字 */
    private void setupScreen(ScreenConfig cfg) {
        World world = Bukkit.getWorld(cfg.getWorldName());
        if (world == null) {
            logger.warning("[TWStock] 找不到世界: " + cfg.getWorldName() + "（螢幕 id=" + cfg.getId() + " 略過）");
            return;
        }

        BlockDisplay panel = setupPanel(cfg, world);

        Vector normal = cfg.getFacing().normalVector();
        Vector right = cfg.getFacing().rightVector();

        // 螢幕左下角座標
        Location corner = new Location(world, cfg.getX(), cfg.getY(), cfg.getZ());

        // 水平置中的位移：往右移動半個螢幕寬度(1.5格)，再往正面方向推出一點點深度避免貼圖閃爍
        Vector horizontalCenterOffset = right.clone().multiply(SCREEN_WIDTH / 2.0)
                .add(normal.clone().multiply(TEXT_DEPTH_OFFSET));

        // 把 2 格高的螢幕平均切成 3 段，每排文字的中心 y 座標
        double bandHeight = SCREEN_HEIGHT / 3.0;
        double topY = cfg.getY() + bandHeight * 2.5;
        double midY = cfg.getY() + bandHeight * 1.5;
        double bottomY = cfg.getY() + bandHeight * 0.5;

        Location topLoc = corner.clone().add(horizontalCenterOffset);
        topLoc.setY(topY);
        topLoc.setDirection(normal);

        Location midLoc = corner.clone().add(horizontalCenterOffset);
        midLoc.setY(midY);
        midLoc.setDirection(normal);

        Location bottomLoc = corner.clone().add(horizontalCenterOffset);
        bottomLoc.setY(bottomY);
        bottomLoc.setDirection(normal);

        TextDisplay top = findOrCreateText(world, topLoc, tagFor(cfg.getId(), "top"), TOP_SCALE);
        TextDisplay mid = findOrCreateText(world, midLoc, tagFor(cfg.getId(), "mid"), MID_SCALE);
        TextDisplay bottom = findOrCreateText(world, bottomLoc, tagFor(cfg.getId(), "bottom"), BOTTOM_SCALE);

        spawnedScreens.put(cfg.getId(), new ScreenEntities(panel, top, mid, bottom));

        // 剛生成時先顯示一個「等待資料中」的預設文字，避免螢幕空白
        top.setText(ChatColor.GRAY + "等待資料中...");
        mid.setText(ChatColor.GRAY + "--");
        bottom.setText(ChatColor.GRAY + "--");
    }

    /**
     * 生成（或沿用）玻璃面板 BlockDisplay。
     * 詳細的座標推導請看類別最上方的註解。
     */
    private BlockDisplay setupPanel(ScreenConfig cfg, World world) {
        PanelBounds bounds = computePanelBounds(cfg);

        Location anchorLoc = new Location(world, bounds.anchorX, bounds.anchorY, bounds.anchorZ);
        String tag = tagFor(cfg.getId(), "panel");

        BlockDisplay existing = findExistingByTag(world, anchorLoc, tag, BlockDisplay.class);
        if (existing != null) {
            existing.teleport(anchorLoc);
            applyPanelScale(existing, bounds);
            return existing;
        }

        return world.spawn(anchorLoc, BlockDisplay.class, entity -> {
            entity.addScoreboardTag(tag);
            entity.addScoreboardTag(GLOBAL_TAG);

            entity.setBlock(COLOR_NORMAL.createBlockData());
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setPersistent(true); // 確保會隨區塊一起存檔，重開伺服器不會消失

            applyPanelScale(entity, bounds);
        });
    }

    /** 用 Transformation 把 1x1x1 的方塊拉伸成 bounds 算出來的寬/高/厚尺寸 */
    private void applyPanelScale(BlockDisplay display, PanelBounds bounds) {
        Transformation t = new Transformation(
                new Vector3f(0, 0, 0),                                   // 位移：不額外偏移（縮放直接從錨點開始）
                new AxisAngle4f(0, 0, 0, 1),                              // 左旋轉：不旋轉
                new Vector3f((float) bounds.scaleX, (float) bounds.scaleY, (float) bounds.scaleZ),
                new AxisAngle4f(0, 0, 0, 1)                               // 右旋轉：不旋轉
        );
        display.setTransformation(t);
    }

    /**
     * 計算玻璃面板的錨點座標與三個軸的縮放值。
     *
     * 概念：
     *   1. 先把「使用者填的左下角座標」往左、往下各推 PANEL_BORDER，得到「含邊框後的左下角」
     *   2. 高度(Y軸)永遠往上延伸，直接用這個含邊框的 Y 當錨點、縮放 (2 + 2*border)
     *   3. 寬度方向要看 facing：
     *      - facing 是南/北 -> 寬度沿世界 X 軸；facing 是東/西 -> 寬度沿世界 Z 軸
     *      - 因為 BlockDisplay 只能往「正方向」延伸，如果螢幕的「右方向」剛好是那個軸的負方向
     *        （例如 facing=north 時右方向是 -X），錨點就要再往回推一個「渲染寬度」的距離，
     *        確保錨點永遠落在該軸數值最小的那一側
     *   4. 厚度方向（跟寬度方向相反的那個水平軸）保持很薄，並置中在使用者原本填的座標上
     */
    private PanelBounds computePanelBounds(ScreenConfig cfg) {
        Vector right = cfg.getFacing().rightVector();

        double renderWidth = SCREEN_WIDTH + PANEL_BORDER * 2;
        double renderHeight = SCREEN_HEIGHT + PANEL_BORDER * 2;

        // 高度方向：永遠是 +Y，沒有方向問題
        double anchorY = cfg.getY() - PANEL_BORDER;

        double anchorX;
        double anchorZ;
        double scaleX;
        double scaleZ;

        if (right.getX() != 0) {
            // 寬度沿世界 X 軸延伸（螢幕朝南或朝北），厚度(薄片)沿 Z 軸
            double borderedCornerX = cfg.getX() - right.getX() * PANEL_BORDER;
            anchorX = (right.getX() > 0) ? borderedCornerX : borderedCornerX - renderWidth;
            scaleX = renderWidth;

            anchorZ = cfg.getZ() - PANEL_THICKNESS / 2.0;
            scaleZ = PANEL_THICKNESS;
        } else {
            // 寬度沿世界 Z 軸延伸（螢幕朝東或朝西），厚度(薄片)沿 X 軸
            // —— 這就是「把 X 軸縮放到很小」對應的那個情境
            double borderedCornerZ = cfg.getZ() - right.getZ() * PANEL_BORDER;
            anchorZ = (right.getZ() > 0) ? borderedCornerZ : borderedCornerZ - renderWidth;
            scaleZ = renderWidth;

            anchorX = cfg.getX() - PANEL_THICKNESS / 2.0;
            scaleX = PANEL_THICKNESS;
        }

        return new PanelBounds(anchorX, anchorY, anchorZ, scaleX, renderHeight, scaleZ);
    }

    /** 在指定位置附近尋找有沒有已經生成過、帶有相同 tag 的 TextDisplay；沒有的話就生成一個新的 */
    private TextDisplay findOrCreateText(World world, Location loc, String tag, float scale) {
        TextDisplay existing = findExistingByTag(world, loc, tag, TextDisplay.class);
        if (existing != null) {
            // 沿用既有實體：更新位置/角度（避免設定檔座標改了但實體沒跟著動）
            existing.teleport(loc);
            applyTextScale(existing, scale);
            return existing;
        }

        return world.spawn(loc, TextDisplay.class, entity -> {
            entity.addScoreboardTag(tag);
            entity.addScoreboardTag(GLOBAL_TAG);

            // FIXED：文字方向固定跟著實體的角度，不會像預設那樣一直轉向去面對玩家
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setAlignment(TextDisplay.TextAlignment.CENTER);
            entity.setLineWidth(500);       // 設大一點避免文字自動換行
            entity.setShadowed(true);        // 文字加陰影，在各種背景下都比較好辨識
            entity.setSeeThrough(false);     // 不要穿透方塊顯示（比較像真實螢幕）
            entity.setPersistent(true);      // 確保會隨區塊一起存檔，重開伺服器不會消失

            applyTextScale(entity, scale);
        });
    }

    /** 用 Transformation 設定文字的放大倍率（平移量與旋轉都維持不變，只調整 scale） */
    private void applyTextScale(TextDisplay display, float scale) {
        Transformation t = new Transformation(
                new Vector3f(0, 0, 0),                 // 位移：不額外偏移
                new AxisAngle4f(0, 0, 0, 1),            // 左旋轉：不旋轉（單位旋轉）
                new Vector3f(scale, scale, scale),      // 縮放：三軸等比放大
                new AxisAngle4f(0, 0, 0, 1)              // 右旋轉：不旋轉
        );
        display.setTransformation(t);
    }

    /** 在座標附近（5 格範圍內）尋找帶有指定 tag、且型別符合的實體 */
    private <T extends Entity> T findExistingByTag(World world, Location loc, String tag, Class<T> type) {
        for (Entity entity : world.getNearbyEntities(loc, 5, 5, 5)) {
            if (type.isInstance(entity) && entity.getScoreboardTags().contains(tag)) {
                return type.cast(entity);
            }
        }
        return null;
    }

    private String tagFor(String screenId, String row) {
        return "twstock_screen_" + screenId + "_" + row;
    }

    /** 實際把最新股票資料寫進三排文字（必須在主執行緒呼叫） */
    private void updateScreenText(ScreenConfig cfg, StockData data) {
        ScreenEntities entities = spawnedScreens.get(cfg.getId());
        if (entities == null) {
            // 理論上不該發生（loadAndSpawn 時就會建立），保險起見這裡重新生成一次
            setupScreen(cfg);
            entities = spawnedScreens.get(cfg.getId());
            if (entities == null) {
                return;
            }
        }

        double change = data.getChange();
        ChatColor changeColor = change > 0 ? ChatColor.RED   // 台股慣例：漲紅跌綠
                : change < 0 ? ChatColor.GREEN
                : ChatColor.WHITE;
        String arrow = change > 0 ? "▲" : change < 0 ? "▼" : "-";

        // 上排：股票名稱與代號
        String topText = ChatColor.AQUA + "" + ChatColor.BOLD + data.getName()
                + ChatColor.RESET + ChatColor.AQUA + " (" + data.getCode() + ")";

        // 中排：目前成交價（搭配 MID_SCALE 放大，視覺上會是最顯眼的數字）
        String midText = changeColor + "" + ChatColor.BOLD
                + String.format("%.2f", data.getCurrentPrice());

        // 下排：漲跌金額、漲跌幅、成交量，分兩行
        String bottomLine1 = changeColor + arrow + " "
                + String.format("%.2f", Math.abs(change))
                + " (" + String.format("%.2f", data.getChangePercent()) + "%)";
        String bottomLine2 = ChatColor.YELLOW + "量: " + data.getVolume() + " 張";
        String bottomText = bottomLine1 + "\n" + bottomLine2;

        entities.top.setText(topText);
        entities.mid.setText(midText);
        entities.bottom.setText(bottomText);
    }

    /** 依照漲停/跌停狀態切換玻璃面板顏色（必須在主執行緒呼叫） */
    private void updatePanelColor(ScreenConfig cfg, StockData data) {
        ScreenEntities entities = spawnedScreens.get(cfg.getId());
        if (entities == null || entities.panel == null || entities.panel.isDead()) {
            return;
        }

        Material targetColor;
        if (data.isLimitUp()) {
            targetColor = COLOR_LIMIT_UP;
        } else if (data.isLimitDown()) {
            targetColor = COLOR_LIMIT_DOWN;
        } else {
            targetColor = COLOR_NORMAL;
        }

        // 每次都直接設定即可，Bukkit/Paper 內部會處理「顏色沒變就不用重新渲染」的最佳化，
        // 不需要我們自己額外判斷「顏色跟上次一樣就跳過」
        entities.panel.setBlock(targetColor.createBlockData());
    }

    /** 用來描述玻璃面板錨點座標與三軸縮放值的小容器 */
    private static class PanelBounds {
        final double anchorX;
        final double anchorY;
        final double anchorZ;
        final double scaleX;
        final double scaleY;
        final double scaleZ;

        PanelBounds(double anchorX, double anchorY, double anchorZ,
                    double scaleX, double scaleY, double scaleZ) {
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.anchorZ = anchorZ;
            this.scaleX = scaleX;
            this.scaleY = scaleY;
            this.scaleZ = scaleZ;
        }
    }

    /** 單純用來把一個螢幕的玻璃面板 + 三個 TextDisplay 實體包在一起的小容器 */
    private static class ScreenEntities {
        final BlockDisplay panel;
        final TextDisplay top;
        final TextDisplay mid;
        final TextDisplay bottom;

        ScreenEntities(BlockDisplay panel, TextDisplay top, TextDisplay mid, TextDisplay bottom) {
            this.panel = panel;
            this.top = top;
            this.mid = mid;
            this.bottom = bottom;
        }
    }
}

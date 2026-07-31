package me.cyperion.stockPlugin.Display;

/**
 * ScreenConfig
 * -------------
 * 對應 config.yml 裡 displays 清單中的一筆設定，
 * 代表世界中一塊 3x2 的股票顯示螢幕。
 *
 * x, y, z 是螢幕「左下角」的座標——也就是你搭建 BlockDisplay 螢幕時，
 * 最左下角那個方塊的座標（面向螢幕正面時，最左下角那一格）。
 */
public class ScreenConfig {

    private final String id;
    private final String stockFullKey;
    private final String worldName;
    private final double x;
    private final double y;
    private final double z;
    private final ScreenFacing facing;

    public ScreenConfig(String id, String stockFullKey, String worldName,
                         double x, double y, double z, ScreenFacing facing) {
        this.id = id;
        this.stockFullKey = stockFullKey;
        this.worldName = worldName;
        this.x = x;
        this.y = y;
        this.z = z;
        this.facing = facing;
    }

    public String getId() {
        return id;
    }

    public String getStockFullKey() {
        return stockFullKey;
    }

    public String getWorldName() {
        return worldName;
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getZ() {
        return z;
    }

    public ScreenFacing getFacing() {
        return facing;
    }
}

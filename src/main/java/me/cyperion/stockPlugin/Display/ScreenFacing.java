package me.cyperion.stockPlugin.Display;

import org.bukkit.util.Vector;

/**
 * ScreenFacing
 * -------------
 * 代表螢幕「面向」的方位：螢幕正面（可以讀到文字的那一面）朝向哪個方位。
 *
 * 例如 facing = NORTH，代表螢幕正面朝北，
 * 也就是玩家要站在螢幕的「北邊」、面向南方，才能正常讀到文字。
 *
 * 這個 enum 提供兩個關鍵向量的換算：
 *   - normalVector：螢幕正面朝向的方向（法向量），同時也是 TextDisplay 實體要面對的方向
 *   - rightVector：從「玩家的角度看著螢幕」時，往右邊移動的方向
 *                  （用來計算螢幕上每一橫排文字要往哪個方向水平置中）
 *
 * 方向推導（如果你想自己驗證數學）：
 *   假設螢幕面向的羅盤方位角是 F（北=0, 東=90, 南=180, 西=270），
 *   玩家會站在正面那一側、背對 F 方向看過去，也就是玩家面向角度 = F + 180。
 *   玩家的右手方向 = 玩家面向角度 + 90 = F + 270 = F - 90。
 *   換算成方位：北(0)-90 = 西 → 面向北的螢幕，「螢幕右側」對應世界座標的西方（-X）。
 *   這也是下面 rightVector 對照表的由來。
 */
public enum ScreenFacing {
    NORTH,
    SOUTH,
    EAST,
    WEST;

    /**
     * 把設定檔字串轉換成 ScreenFacing。
     * 支援英文（north/south/east/west）與中文（北/南/東/西），不分大小寫。
     */
    public static ScreenFacing fromString(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("facing 不可為空");
        }
        String s = raw.trim().toLowerCase();
        switch (s) {
            case "north":
            case "北":
                return NORTH;
            case "south":
            case "南":
                return SOUTH;
            case "east":
            case "東":
                return EAST;
            case "west":
            case "西":
                return WEST;
            default:
                throw new IllegalArgumentException(
                        "無法辨識的 facing 設定: " + raw + "（請填 north/south/east/west 或 北/南/東/西）");
        }
    }

    /** 螢幕正面朝向的方向向量（水平面，y 分量恆為 0） */
    public Vector normalVector() {
        switch (this) {
            case NORTH: return new Vector(0, 0, -1);
            case SOUTH: return new Vector(0, 0, 1);
            case EAST:  return new Vector(1, 0, 0);
            case WEST:  return new Vector(-1, 0, 0);
            default: throw new IllegalStateException("unreachable");
        }
    }

    /**
     * 從「站在螢幕正面看過去的玩家」角度，往右邊移動的方向向量。
     * 用來把 3 個字排在水平置中的位置。
     */
    public Vector rightVector() {
        Vector n = normalVector();
        // 數學推導見類別註解：right = (normal.z, 0, -normal.x)
        return new Vector(n.getZ(), 0, -n.getX());
    }
}

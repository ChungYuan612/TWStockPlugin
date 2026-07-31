package me.cyperion.stockPlugin.Command;
import me.cyperion.stockPlugin.Display.ScreenConfig;
import me.cyperion.stockPlugin.Display.TextDisplayUpdater;
import me.cyperion.stockPlugin.Model.StockData;
import me.cyperion.stockPlugin.StockManager;
import me.cyperion.stockPlugin.StockPlugin;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * StockCommand
 * -------------
 * 處理 /stock 指令的所有子指令。
 *
 * 用法：
 *   /stock <代號>          查詢單一股票（可以只打數字代號，例如 "2330"，也可以打完整代號 "tse_2330"）
 *   /stock list            列出目前追蹤中的所有股票與最新價格
 *   /stock add <代號>      新增追蹤股票（需要 twstock.admin 權限）
 *   /stock remove <代號>   移除追蹤股票（需要 twstock.admin 權限）
 *   /stock reload          重新載入 config.yml（需要 twstock.admin 權限）
 *   /stock screen list     列出目前設定的所有螢幕
 *   /stock screen remove <id>  刪除指定 id 的螢幕（會移除世界中的 TextDisplay 實體，需要 twstock.admin 權限）
 */
public class StockCommand implements CommandExecutor, TabCompleter {

    private final StockPlugin plugin;
    private final StockManager stockManager;
    private final TextDisplayUpdater textDisplayUpdater;

    public StockCommand(StockPlugin plugin, StockManager stockManager, TextDisplayUpdater textDisplayUpdater) {
        this.plugin = plugin;
        this.stockManager = stockManager;
        this.textDisplayUpdater = textDisplayUpdater;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sendUsage(sender);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);

        switch (sub) {
            case "list":
                handleList(sender);
                return true;

            case "add":
                if (!sender.hasPermission("twstock.admin")) {
                    sender.sendMessage(ChatColor.RED + "你沒有權限執行這個指令");
                    return true;
                }
                if (args.length < 2) {
                    sender.sendMessage(ChatColor.RED + "用法: /stock add <代號>");
                    return true;
                }
                handleAdd(sender, args[1]);
                return true;

            case "remove":
                if (!sender.hasPermission("twstock.admin")) {
                    sender.sendMessage(ChatColor.RED + "你沒有權限執行這個指令");
                    return true;
                }
                if (args.length < 2) {
                    sender.sendMessage(ChatColor.RED + "用法: /stock remove <代號>");
                    return true;
                }
                handleRemove(sender, args[1]);
                return true;

            case "reload":
                if (!sender.hasPermission("twstock.admin")) {
                    sender.sendMessage(ChatColor.RED + "你沒有權限執行這個指令");
                    return true;
                }
                handleReload(sender);
                return true;

            case "screen":
                handleScreen(sender, args);
                return true;

            default:
                // 不是上面幾個關鍵字的話，當成是在查詢股票代號
                handleQuery(sender, args[0]);
                return true;
        }
    }

    /** /stock <代號> 查詢單一股票 */
    private void handleQuery(CommandSender sender, String rawCode) {
        String fullKey = normalizeToFullKey(rawCode);
        StockData data = stockManager.getStock(fullKey);

        if (data == null) {
            sender.sendMessage(ChatColor.RED + "查無資料：" + rawCode
                    + "（可能尚未加入追蹤清單，或還沒抓到第一筆資料，試試 /stock add " + rawCode + "）");
            return;
        }

        sender.sendMessage(formatStockLine(data));
    }

    /** /stock list 列出所有追蹤中的股票 */
    private void handleList(CommandSender sender) {
        Map<String, StockData> all = stockManager.getAllCachedStocks();

        if (all.isEmpty()) {
            sender.sendMessage(ChatColor.YELLOW + "目前沒有任何股票資料（可能剛啟動還沒抓到第一筆）");
            return;
        }

        sender.sendMessage(ChatColor.GOLD + "===== 台股即時報價 =====");
        for (StockData data : all.values()) {
            sender.sendMessage(formatStockLine(data));
        }
    }

    /** /stock add <代號> */
    private void handleAdd(CommandSender sender, String rawCode) {
        String fullKey = normalizeToFullKey(rawCode);
        boolean added = stockManager.addTrackedStock(fullKey);

        if (added) {
            sender.sendMessage(ChatColor.GREEN + "已新增追蹤：" + fullKey + "，下次更新時會抓取資料");
            // 立刻觸發一次更新，讓使用者不用等到下一個排程週期
            stockManager.refreshNow();
        } else {
            sender.sendMessage(ChatColor.YELLOW + fullKey + " 已經在追蹤清單中了");
        }
    }

    /** /stock remove <代號> */
    private void handleRemove(CommandSender sender, String rawCode) {
        String fullKey = normalizeToFullKey(rawCode);
        boolean removed = stockManager.removeTrackedStock(fullKey);

        if (removed) {
            sender.sendMessage(ChatColor.GREEN + "已移除追蹤：" + fullKey);
        } else {
            sender.sendMessage(ChatColor.YELLOW + "追蹤清單中沒有找到：" + fullKey);
        }
    }

    /** /stock reload 重新載入設定檔 */
    private void handleReload(CommandSender sender) {
        plugin.reloadPluginConfig();
        sender.sendMessage(ChatColor.GREEN + "設定檔已重新載入");
    }

    /**
     * /stock screen ...
     * 目前支援兩個子指令：
     *   /stock screen list          列出所有設定的螢幕（id、綁定股票、座標、朝向）
     *   /stock screen remove <id>   刪除指定 id 的螢幕（移除世界中的 TextDisplay 實體，需要 twstock.admin 權限）
     */
    private void handleScreen(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "用法: /stock screen <list|remove> [id]");
            return;
        }

        String screenSub = args[1].toLowerCase(Locale.ROOT);

        if (screenSub.equals("list")) {
            handleScreenList(sender);
            return;
        }

        if (screenSub.equals("remove")) {
            if (!sender.hasPermission("twstock.admin")) {
                sender.sendMessage(ChatColor.RED + "你沒有權限執行這個指令");
                return;
            }
            if (args.length < 3) {
                sender.sendMessage(ChatColor.RED + "用法: /stock screen remove <id>");
                return;
            }
            handleScreenRemove(sender, args[2]);
            return;
        }

        sender.sendMessage(ChatColor.RED + "未知的子指令，用法: /stock screen <list|remove> [id]");
    }

    private void handleScreenList(CommandSender sender) {
        Map<String, ScreenConfig> screens = textDisplayUpdater.getScreenConfigs();

        if (screens.isEmpty()) {
            sender.sendMessage(ChatColor.YELLOW + "目前沒有任何螢幕設定（請到 config.yml 的 displays 區塊新增）");
            return;
        }

        sender.sendMessage(ChatColor.GOLD + "===== 已設定的螢幕 =====");
        for (ScreenConfig cfg : screens.values()) {
            sender.sendMessage(String.format("%s%s %s- 股票: %s%s %s世界: %s %s(%.0f, %.0f, %.0f) 朝向: %s",
                    ChatColor.AQUA, cfg.getId(),
                    ChatColor.WHITE, ChatColor.GRAY, cfg.getStockFullKey(),
                    ChatColor.WHITE, cfg.getWorldName(),
                    ChatColor.WHITE, cfg.getX(), cfg.getY(), cfg.getZ(),
                    cfg.getFacing()));
        }
    }

    private void handleScreenRemove(CommandSender sender, String screenId) {
        boolean removed = textDisplayUpdater.removeScreen(screenId);

        if (removed) {
            sender.sendMessage(ChatColor.GREEN + "已刪除螢幕：" + screenId
                    + ChatColor.GRAY + "（記得同時把 config.yml 裡對應的 displays 設定刪掉，不然下次 reload 又會重新生成）");
        } else {
            sender.sendMessage(ChatColor.YELLOW + "找不到 id 為 " + screenId + " 的螢幕");
        }
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "===== TWStock 指令說明 =====");
        sender.sendMessage(ChatColor.YELLOW + "/stock <代號>" + ChatColor.WHITE + " - 查詢股票");
        sender.sendMessage(ChatColor.YELLOW + "/stock list" + ChatColor.WHITE + " - 列出所有追蹤股票");
        sender.sendMessage(ChatColor.YELLOW + "/stock add <代號>" + ChatColor.WHITE + " - 新增追蹤（管理員）");
        sender.sendMessage(ChatColor.YELLOW + "/stock remove <代號>" + ChatColor.WHITE + " - 移除追蹤（管理員）");
        sender.sendMessage(ChatColor.YELLOW + "/stock reload" + ChatColor.WHITE + " - 重新載入設定（管理員）");
        sender.sendMessage(ChatColor.YELLOW + "/stock screen list" + ChatColor.WHITE + " - 列出所有螢幕");
        sender.sendMessage(ChatColor.YELLOW + "/stock screen remove <id>" + ChatColor.WHITE + " - 刪除螢幕（管理員）");
    }

    /**
     * 把使用者輸入的代號正規化成完整代號（帶市場前綴）。
     * - 如果使用者輸入的已經含有 "tse_" 或 "otc_" 前綴，就原封不動使用
     * - 如果只輸入純數字代號（例如 "2330"），預設補上 "tse_" 前綴
     *   （因為大多數常見的個股都是上市股票；如果是上櫃股票，使用者需要自己打完整的 "otc_代號"）
     */
    private String normalizeToFullKey(String rawInput) {
        String trimmed = rawInput.trim().toLowerCase(Locale.ROOT);
        if (trimmed.startsWith("tse_") || trimmed.startsWith("otc_")) {
            return trimmed;
        }
        return "tse_" + trimmed;
    }

    /** 把 StockData 格式化成一行好看的聊天室文字，附漲跌顏色 */
    private String formatStockLine(StockData data) {
        double change = data.getChange();
        ChatColor color = change > 0 ? ChatColor.RED   // 台股習慣：漲是紅色
                : change < 0 ? ChatColor.GREEN          // 跌是綠色
                : ChatColor.WHITE;

        String arrow = change > 0 ? "▲" : change < 0 ? "▼" : "-";

        return String.format("%s%s(%s) %s%.2f  %s%s%.2f (%.2f%%)",
                ChatColor.AQUA, data.getName(), data.getCode(),
                ChatColor.WHITE, data.getCurrentPrice(),
                color, arrow, Math.abs(change), data.getChangePercent());
    }

    /** Tab 自動完成：輸入 /stock 後按 Tab 時，提示子指令與目前追蹤中的代號 */
    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> suggestions = new ArrayList<>();

        if (args.length == 1) {
            suggestions.add("list");
            suggestions.add("add");
            suggestions.add("remove");
            suggestions.add("reload");
            suggestions.add("screen");
            // 也把目前追蹤中的股票代號列出來，方便查詢時自動完成
            suggestions.addAll(stockManager.getTrackedStocks());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("screen")) {
            suggestions.add("list");
            suggestions.add("remove");
        } else if (args.length == 3 && args[0].equalsIgnoreCase("screen") && args[1].equalsIgnoreCase("remove")) {
            // 提示目前已存在的螢幕 id，方便刪除時打錯字
            suggestions.addAll(textDisplayUpdater.getScreenConfigs().keySet());
        }

        String current = args[args.length - 1].toLowerCase(Locale.ROOT);
        suggestions.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(current));
        return suggestions;
    }
}

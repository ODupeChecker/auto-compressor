package com.example.autocompressor;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public class AutoCompressorPlugin extends JavaPlugin {
    private static final List<CompressionRecipe> ORE_RECIPES = Arrays.asList(
        new CompressionRecipe(Material.DIAMOND, 18),
        new CompressionRecipe(Material.EMERALD, 18),
        new CompressionRecipe(Material.GOLD_INGOT, 18),
        new CompressionRecipe(Material.IRON_INGOT, 18),
        new CompressionRecipe(Material.REDSTONE, 48),
        new CompressionRecipe(Material.LAPIS_LAZULI, 48)
    );

    private static final List<CompressionRecipe> BLOCK_RECIPES = Arrays.asList(
        new CompressionRecipe(Material.DIAMOND_BLOCK, 3),
        new CompressionRecipe(Material.EMERALD_BLOCK, 3),
        new CompressionRecipe(Material.IRON_BLOCK, 3),
        new CompressionRecipe(Material.GOLD_BLOCK, 3),
        new CompressionRecipe(Material.REDSTONE_BLOCK, 12),
        new CompressionRecipe(Material.LAPIS_BLOCK, 12)
    );

    private NamespacedKey compressorKey;
    private ItemStack compressorItem;
    private ItemStack coinItem;
    private ItemStack compressedCoinItem;
    private int compressionSpeed;
    private BukkitTask compressionTask;

    @Override
    public void onEnable() {
        compressorKey = new NamespacedKey(this, "auto_compressor");
        compressorItem = createCompressorItem();
        saveDefaultConfig();
        loadSettings();
        Objects.requireNonNull(getCommand("setcoin"), "setcoin command missing").setExecutor(this);
        Objects.requireNonNull(getCommand("setcompcoin"), "setcompcoin command missing").setExecutor(this);
        Objects.requireNonNull(getCommand("getcompressor"), "getcompressor command missing").setExecutor(this);
        Objects.requireNonNull(getCommand("compspeed"), "compspeed command missing").setExecutor(this);
        startCompressionTask();
    }

    @Override
    public void onDisable() {
        if (compressionTask != null) {
            compressionTask.cancel();
            compressionTask = null;
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.isOp()) {
            sender.sendMessage(ChatColor.RED + "Only operators can use this command.");
            return true;
        }

        switch (command.getName().toLowerCase()) {
            case "setcoin":
                handleSetCoin(sender);
                return true;
            case "setcompcoin":
                handleSetCompCoin(sender);
                return true;
            case "getcompressor":
                handleGetCompressor(sender);
                return true;
            case "compspeed":
                handleCompSpeed(sender, args);
                return true;
            default:
                return false;
        }
    }

    private void handleSetCoin(CommandSender sender) {
        Optional<Player> player = getPlayerSender(sender);
        if (player.isEmpty()) {
            sender.sendMessage(ChatColor.RED + "Only players can use this command.");
            return;
        }

        ItemStack held = player.get().getInventory().getItemInMainHand();
        if (held == null || held.getType() == Material.AIR) {
            sender.sendMessage(ChatColor.RED + "Hold an item in your main hand to set the Coin.");
            return;
        }

        coinItem = held.clone();
        coinItem.setAmount(1);
        saveItemToConfig("coin", coinItem);
        sender.sendMessage(ChatColor.GREEN + "Coin item set.");
    }

    private void handleSetCompCoin(CommandSender sender) {
        Optional<Player> player = getPlayerSender(sender);
        if (player.isEmpty()) {
            sender.sendMessage(ChatColor.RED + "Only players can use this command.");
            return;
        }

        ItemStack held = player.get().getInventory().getItemInMainHand();
        if (held == null || held.getType() == Material.AIR) {
            sender.sendMessage(ChatColor.RED + "Hold an item in your main hand to set the Compressed Coin.");
            return;
        }

        compressedCoinItem = held.clone();
        compressedCoinItem.setAmount(1);
        saveItemToConfig("compressedCoin", compressedCoinItem);
        sender.sendMessage(ChatColor.GREEN + "Compressed Coin item set.");
    }

    private void handleGetCompressor(CommandSender sender) {
        Optional<Player> player = getPlayerSender(sender);
        if (player.isEmpty()) {
            sender.sendMessage(ChatColor.RED + "Only players can use this command.");
            return;
        }

        player.get().getInventory().addItem(compressorItem.clone());
        sender.sendMessage(ChatColor.GREEN + "Auto Compressor given.");
    }

    private void handleCompSpeed(CommandSender sender, String[] args) {
        if (args.length != 1) {
            sender.sendMessage(ChatColor.RED + "Usage: /compspeed <0-10>");
            return;
        }

        int speed;
        try {
            speed = Integer.parseInt(args[0]);
        } catch (NumberFormatException ex) {
            sender.sendMessage(ChatColor.RED + "Speed must be a number between 0 and 10.");
            return;
        }

        if (speed < 0 || speed > 10) {
            sender.sendMessage(ChatColor.RED + "Speed must be between 0 and 10.");
            return;
        }

        compressionSpeed = speed;
        getConfig().set("compressionSpeed", compressionSpeed);
        saveConfig();
        startCompressionTask();
        sender.sendMessage(ChatColor.GREEN + "Compression speed set to " + speed + ".");
    }

    private Optional<Player> getPlayerSender(CommandSender sender) {
        if (sender instanceof Player) {
            return Optional.of((Player) sender);
        }
        return Optional.empty();
    }

    private void loadSettings() {
        FileConfiguration config = getConfig();
        coinItem = config.getItemStack("coin");
        compressedCoinItem = config.getItemStack("compressedCoin");
        compressionSpeed = config.getInt("compressionSpeed", 5);
    }

    private void saveItemToConfig(String path, ItemStack item) {
        getConfig().set(path, item);
        saveConfig();
    }

    private ItemStack createCompressorItem() {
        ItemStack item = new ItemStack(Material.NETHER_STAR, 1);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', "&5&lAuto Compressor"));
        meta.setLore(Arrays.asList(
            ChatColor.translateAlternateColorCodes('&', "&5An item that automatically compresses ores and blocks into coins"),
            ChatColor.translateAlternateColorCodes('&', "&e&lLegendary Item"),
            ChatColor.translateAlternateColorCodes('&', "&e&lONLY WORKS IN OFFHAND")
        ));
        meta.getPersistentDataContainer().set(compressorKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isCompressor(ItemStack item) {
        if (item == null || item.getType() != Material.NETHER_STAR) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        return meta.getPersistentDataContainer().has(compressorKey, PersistentDataType.BYTE);
    }

    private void startCompressionTask() {
        if (compressionTask != null) {
            compressionTask.cancel();
        }
        long period = compressionSpeed == 0 ? 1L : compressionSpeed * 20L;
        compressionTask = Bukkit.getScheduler().runTaskTimer(this, this::runCompressionTick, period, period);
    }

    private void runCompressionTick() {
        if (coinItem == null) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            ItemStack offhand = player.getInventory().getItemInOffHand();
            if (!isCompressor(offhand)) {
                continue;
            }
            compressInventory(player);
        }
    }

    private void compressInventory(Player player) {
        Inventory inventory = player.getInventory();
        smeltRawOres(inventory);
        if (tryCompressMaterials(player, inventory, ORE_RECIPES)) {
            return;
        }
        if (tryCompressMaterials(player, inventory, BLOCK_RECIPES)) {
            return;
        }
        tryCompressCoins(player, inventory);
    }

    private void smeltRawOres(Inventory inventory) {
        int rawIron = countMaterial(inventory, Material.RAW_IRON);
        int rawGold = countMaterial(inventory, Material.RAW_GOLD);
        if (rawIron > 0) {
            removeMaterial(inventory, Material.RAW_IRON, rawIron);
            addMaterialStacking(inventory, new ItemStack(Material.IRON_INGOT), rawIron);
        }
        if (rawGold > 0) {
            removeMaterial(inventory, Material.RAW_GOLD, rawGold);
            addMaterialStacking(inventory, new ItemStack(Material.GOLD_INGOT), rawGold);
        }
    }

    private boolean tryCompressMaterials(Player player, Inventory inventory, List<CompressionRecipe> recipes) {
        for (CompressionRecipe recipe : recipes) {
            int count = countMaterial(inventory, recipe.material());
            if (count >= recipe.amount()) {
                removeMaterial(inventory, recipe.material(), recipe.amount());
                addCoinItem(player, inventory, coinItem);
                return true;
            }
        }
        return false;
    }

    private void tryCompressCoins(Player player, Inventory inventory) {
        if (compressedCoinItem == null) {
            return;
        }
        int coinCount = countSimilar(inventory, coinItem);
        if (coinCount >= 64) {
            removeSimilar(inventory, coinItem, 64);
            addCoinItem(player, inventory, compressedCoinItem);
        }
    }

    private void addCoinItem(Player player, Inventory inventory, ItemStack coin) {
        int leftover = addMaterialStacking(inventory, coin.clone(), 1);
        if (leftover > 0) {
            player.getWorld().dropItemNaturally(player.getLocation(), coin.clone());
        }
    }

    private int countMaterial(Inventory inventory, Material material) {
        int total = 0;
        for (ItemStack item : inventory.getStorageContents()) {
            if (item != null && item.getType() == material) {
                total += item.getAmount();
            }
        }
        return total;
    }

    private void removeMaterial(Inventory inventory, Material material, int amount) {
        ItemStack[] contents = inventory.getStorageContents();
        for (int i = 0; i < contents.length && amount > 0; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType() != material) {
                continue;
            }
            int take = Math.min(amount, item.getAmount());
            item.setAmount(item.getAmount() - take);
            amount -= take;
            if (item.getAmount() <= 0) {
                contents[i] = null;
            }
        }
        inventory.setStorageContents(contents);
    }

    private int countSimilar(Inventory inventory, ItemStack target) {
        if (target == null) {
            return 0;
        }
        int total = 0;
        for (ItemStack item : inventory.getStorageContents()) {
            if (item != null && item.isSimilar(target)) {
                total += item.getAmount();
            }
        }
        return total;
    }

    private void removeSimilar(Inventory inventory, ItemStack target, int amount) {
        ItemStack[] contents = inventory.getStorageContents();
        for (int i = 0; i < contents.length && amount > 0; i++) {
            ItemStack item = contents[i];
            if (item == null || !item.isSimilar(target)) {
                continue;
            }
            int take = Math.min(amount, item.getAmount());
            item.setAmount(item.getAmount() - take);
            amount -= take;
            if (item.getAmount() <= 0) {
                contents[i] = null;
            }
        }
        inventory.setStorageContents(contents);
    }

    private int addMaterialStacking(Inventory inventory, ItemStack baseItem, int amount) {
        ItemStack[] contents = inventory.getStorageContents();
        int maxStack = baseItem.getMaxStackSize();

        for (int i = 0; i < contents.length && amount > 0; i++) {
            ItemStack item = contents[i];
            if (item == null || !item.isSimilar(baseItem)) {
                continue;
            }
            int space = maxStack - item.getAmount();
            if (space <= 0) {
                continue;
            }
            int toAdd = Math.min(space, amount);
            item.setAmount(item.getAmount() + toAdd);
            amount -= toAdd;
        }

        for (int i = 0; i < contents.length && amount > 0; i++) {
            if (contents[i] != null) {
                continue;
            }
            int toAdd = Math.min(maxStack, amount);
            ItemStack newStack = baseItem.clone();
            newStack.setAmount(toAdd);
            contents[i] = newStack;
            amount -= toAdd;
        }

        inventory.setStorageContents(contents);
        return amount;
    }

    private record CompressionRecipe(Material material, int amount) {
    }
}

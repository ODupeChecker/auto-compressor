package com.example.autocompressor;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public class AutoCompressorPlugin extends JavaPlugin implements CommandExecutor {
    private static final int BASE_DELAY_TICKS = 20 * 18;

    private final Map<UUID, Long> lastProcessMillis = new HashMap<>();
    private NamespacedKey compressorKey;
    private ItemStack coinItem;
    private ItemStack compressedCoinItem;
    private int compSpeed;
    private BukkitTask task;

    @Override
    public void onEnable() {
        compressorKey = new NamespacedKey(this, "compressor");
        saveDefaultConfig();
        loadSettings();
        Objects.requireNonNull(getCommand("setcoin")).setExecutor(this);
        Objects.requireNonNull(getCommand("setcompcoin")).setExecutor(this);
        Objects.requireNonNull(getCommand("getcompressor")).setExecutor(this);
        Objects.requireNonNull(getCommand("compspeed")).setExecutor(this);
        startTask();
    }

    @Override
    public void onDisable() {
        if (task != null) {
            task.cancel();
        }
    }

    private void startTask() {
        if (task != null) {
            task.cancel();
        }
        task = Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (coinItem == null) {
                return;
            }
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (!hasCompressor(player)) {
                    continue;
                }
                smeltRawOres(player.getInventory());
                long delayMillis = getDelayMillis();
                if (delayMillis == 0) {
                    compressInstantly(player.getInventory());
                    continue;
                }
                long now = System.currentTimeMillis();
                long last = lastProcessMillis.getOrDefault(player.getUniqueId(), 0L);
                if (now - last < delayMillis) {
                    continue;
                }
                lastProcessMillis.put(player.getUniqueId(), now);
                if (!tryCompressCoins(player.getInventory())) {
                    tryCompressMaterials(player.getInventory());
                }
            }
        }, 1L, 1L);
    }

    private long getDelayMillis() {
        if (compSpeed <= 0) {
            return 0L;
        }
        double factor = compSpeed / 10.0;
        return Math.round(BASE_DELAY_TICKS * 50L * factor);
    }

    private boolean hasCompressor(Player player) {
        ItemStack offhand = player.getInventory().getItemInOffHand();
        if (offhand == null || offhand.getType() != Material.NETHER_STAR) {
            return false;
        }
        ItemMeta meta = offhand.getItemMeta();
        if (meta == null) {
            return false;
        }
        PersistentDataContainer container = meta.getPersistentDataContainer();
        return container.has(compressorKey, PersistentDataType.BYTE);
    }

    private void smeltRawOres(Inventory inventory) {
        convertMaterial(inventory, Material.RAW_IRON, Material.IRON_INGOT);
        convertMaterial(inventory, Material.RAW_GOLD, Material.GOLD_INGOT);
    }

    private void convertMaterial(Inventory inventory, Material from, Material to) {
        int total = countMaterial(inventory, from);
        if (total <= 0) {
            return;
        }
        removeMaterial(inventory, from, total);
        int remaining = total;
        while (remaining > 0) {
            int stackSize = Math.min(remaining, 64);
            inventory.addItem(new ItemStack(to, stackSize));
            remaining -= stackSize;
        }
    }

    private boolean tryCompressCoins(Inventory inventory) {
        if (coinItem == null || compressedCoinItem == null) {
            return false;
        }
        int coinCount = countSimilar(inventory, coinItem);
        if (coinCount < 64) {
            return false;
        }
        ItemStack reward = compressedCoinItem.clone();
        reward.setAmount(1);
        if (!canFitItem(inventory, reward)) {
            return false;
        }
        removeSimilar(inventory, coinItem, 64);
        inventory.addItem(reward);
        return true;
    }

    private void compressInstantly(Inventory inventory) {
        boolean didWork;
        do {
            didWork = tryCompressCoins(inventory);
            if (!didWork) {
                didWork = tryCompressMaterials(inventory);
            }
        } while (didWork);
    }

    private boolean tryCompressMaterials(Inventory inventory) {
        if (coinItem == null) {
            return false;
        }
        List<CompressionRule> rules = List.of(
            new CompressionRule(Material.DIAMOND, 18),
            new CompressionRule(Material.EMERALD, 18),
            new CompressionRule(Material.GOLD_INGOT, 18),
            new CompressionRule(Material.IRON_INGOT, 18),
            new CompressionRule(Material.REDSTONE, 48),
            new CompressionRule(Material.LAPIS_LAZULI, 48),
            new CompressionRule(Material.DIAMOND_BLOCK, 3),
            new CompressionRule(Material.EMERALD_BLOCK, 3),
            new CompressionRule(Material.IRON_BLOCK, 3),
            new CompressionRule(Material.GOLD_BLOCK, 3),
            new CompressionRule(Material.REDSTONE_BLOCK, 12),
            new CompressionRule(Material.LAPIS_BLOCK, 12)
        );
        ItemStack reward = coinItem.clone();
        reward.setAmount(1);
        for (CompressionRule rule : rules) {
            if (countMaterial(inventory, rule.material()) >= rule.amount()) {
                if (!canFitItem(inventory, reward)) {
                    return false;
                }
                removeMaterial(inventory, rule.material(), rule.amount());
                inventory.addItem(reward.clone());
                return true;
            }
        }
        return false;
    }

    private int countMaterial(Inventory inventory, Material material) {
        int count = 0;
        int size = getStorageSize(inventory);
        for (int slot = 0; slot < size; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item != null && item.getType() == material) {
                count += item.getAmount();
            }
        }
        return count;
    }

    private void removeMaterial(Inventory inventory, Material material, int amount) {
        int remaining = amount;
        int size = getStorageSize(inventory);
        for (int slot = 0; slot < size; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.getType() != material) {
                continue;
            }
            int take = Math.min(remaining, item.getAmount());
            item.setAmount(item.getAmount() - take);
            remaining -= take;
            if (item.getAmount() <= 0) {
                inventory.setItem(slot, null);
            }
            if (remaining <= 0) {
                break;
            }
        }
    }

    private int countSimilar(Inventory inventory, ItemStack target) {
        int count = 0;
        int size = getStorageSize(inventory);
        for (int slot = 0; slot < size; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item != null && item.isSimilar(target)) {
                count += item.getAmount();
            }
        }
        return count;
    }

    private void removeSimilar(Inventory inventory, ItemStack target, int amount) {
        int remaining = amount;
        int size = getStorageSize(inventory);
        for (int slot = 0; slot < size; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || !item.isSimilar(target)) {
                continue;
            }
            int take = Math.min(remaining, item.getAmount());
            item.setAmount(item.getAmount() - take);
            remaining -= take;
            if (item.getAmount() <= 0) {
                inventory.setItem(slot, null);
            }
            if (remaining <= 0) {
                break;
            }
        }
    }

    private boolean canFitItem(Inventory inventory, ItemStack item) {
        int maxStack = item.getMaxStackSize();
        int remaining = item.getAmount();
        int size = getStorageSize(inventory);
        for (int slot = 0; slot < size; slot++) {
            ItemStack current = inventory.getItem(slot);
            if (current == null || current.getType().isAir()) {
                remaining -= Math.min(maxStack, remaining);
            } else if (current.isSimilar(item) && current.getAmount() < maxStack) {
                int space = maxStack - current.getAmount();
                remaining -= Math.min(space, remaining);
            }
            if (remaining <= 0) {
                return true;
            }
        }
        return remaining <= 0;
    }

    private int getStorageSize(Inventory inventory) {
        if (inventory instanceof org.bukkit.inventory.PlayerInventory playerInventory) {
            return playerInventory.getStorageContents().length;
        }
        return inventory.getSize();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(ChatColor.RED + "Only players can use this command.");
            return true;
        }
        if (!player.isOp()) {
            player.sendMessage(ChatColor.RED + "You must be an operator to use this command.");
            return true;
        }
        switch (command.getName().toLowerCase()) {
            case "setcoin" -> handleSetCoin(player);
            case "setcompcoin" -> handleSetCompCoin(player);
            case "getcompressor" -> handleGetCompressor(player);
            case "compspeed" -> handleCompSpeed(player, args);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void handleSetCoin(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item == null || item.getType().isAir()) {
            player.sendMessage(ChatColor.RED + "Hold the coin item in your main hand.");
            return;
        }
        coinItem = item.clone();
        coinItem.setAmount(1);
        saveItemToConfig("coin", coinItem);
        player.sendMessage(ChatColor.GREEN + "Coin item set.");
    }

    private void handleSetCompCoin(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item == null || item.getType().isAir()) {
            player.sendMessage(ChatColor.RED + "Hold the compressed coin item in your main hand.");
            return;
        }
        compressedCoinItem = item.clone();
        compressedCoinItem.setAmount(1);
        saveItemToConfig("compressedCoin", compressedCoinItem);
        player.sendMessage(ChatColor.GREEN + "Compressed coin item set.");
    }

    private void handleGetCompressor(Player player) {
        player.getInventory().addItem(createCompressorItem());
        player.sendMessage(ChatColor.LIGHT_PURPLE + "Compressor added to your inventory.");
    }

    private void handleCompSpeed(Player player, String[] args) {
        if (args.length != 1) {
            player.sendMessage(ChatColor.RED + "Usage: /compspeed <0-10>");
            return;
        }
        int speed;
        try {
            speed = Integer.parseInt(args[0]);
        } catch (NumberFormatException ex) {
            player.sendMessage(ChatColor.RED + "Speed must be a number between 0 and 10.");
            return;
        }
        if (speed < 0 || speed > 10) {
            player.sendMessage(ChatColor.RED + "Speed must be between 0 and 10.");
            return;
        }
        compSpeed = speed;
        getConfig().set("compSpeed", compSpeed);
        saveConfig();
        player.sendMessage(ChatColor.GREEN + "Compressor speed set to " + compSpeed + ".");
    }

    private ItemStack createCompressorItem() {
        ItemStack item = new ItemStack(Material.NETHER_STAR);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.DARK_PURPLE + "" + ChatColor.BOLD + "Auto Compressor");
            meta.setLore(List.of(
                ChatColor.DARK_PURPLE + "Automatically Compresses Ores/Blocks Into Coins",
                ChatColor.DARK_PURPLE + "Only works while in offhand",
                ChatColor.YELLOW + "" + ChatColor.BOLD + "Legendary Item"
            ));
            meta.getPersistentDataContainer().set(compressorKey, PersistentDataType.BYTE, (byte) 1);
            item.setItemMeta(meta);
        }
        return item;
    }

    private void loadSettings() {
        FileConfiguration config = getConfig();
        coinItem = loadItemFromConfig("coin");
        if (coinItem != null) {
            coinItem.setAmount(1);
        }
        compressedCoinItem = loadItemFromConfig("compressedCoin");
        if (compressedCoinItem != null) {
            compressedCoinItem.setAmount(1);
        }
        compSpeed = config.getInt("compSpeed", 5);
        if (compSpeed < 0 || compSpeed > 10) {
            compSpeed = 5;
        }
        config.set("compSpeed", compSpeed);
        saveConfig();
    }

    private void saveItemToConfig(String key, ItemStack item) {
        FileConfiguration config = getConfig();
        config.set(key, serializeItem(item));
        saveConfig();
    }

    private ItemStack loadItemFromConfig(String key) {
        String data = getConfig().getString(key);
        if (data == null || data.isBlank()) {
            return null;
        }
        return deserializeItem(data);
    }

    private String serializeItem(ItemStack item) {
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
             BukkitObjectOutputStream dataOutput = new BukkitObjectOutputStream(outputStream)) {
            dataOutput.writeObject(item);
            return Base64.getEncoder().encodeToString(outputStream.toByteArray());
        } catch (IOException ex) {
            getLogger().warning("Failed to serialize item: " + ex.getMessage());
            return "";
        }
    }

    private ItemStack deserializeItem(String data) {
        try (ByteArrayInputStream inputStream = new ByteArrayInputStream(Base64.getDecoder().decode(data));
             BukkitObjectInputStream dataInput = new BukkitObjectInputStream(inputStream)) {
            Object obj = dataInput.readObject();
            if (obj instanceof ItemStack item) {
                return item;
            }
        } catch (IOException | ClassNotFoundException ex) {
            getLogger().warning("Failed to deserialize item: " + ex.getMessage());
        }
        return null;
    }

    private record CompressionRule(Material material, int amount) {
    }
}

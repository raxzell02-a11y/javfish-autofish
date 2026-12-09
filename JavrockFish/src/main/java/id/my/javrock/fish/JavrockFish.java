package id.my.javrock.fish;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;

public final class JavrockFish extends JavaPlugin implements Listener, TabCompleter {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private NamespacedKey rodTierKey;
    private NamespacedKey baitKey;
    private AutoFishManager autoFishManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.rodTierKey = new NamespacedKey(this, "rod_tier");
        this.baitKey = new NamespacedKey(this, "fish_bait");

        this.autoFishManager = new AutoFishManager(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(this.autoFishManager, this);

        if (getCommand("fishauto") != null) {
            getCommand("fishauto").setExecutor(this);
            getCommand("fishauto").setTabCompleter(this);
        }

        getLogger().info("JavrockFish (dengan Auto Fish & konsumsi umpan per tier) berhasil diaktifkan!");
    }

    @Override
    public void onDisable() {
        if (this.autoFishManager != null) {
            this.autoFishManager.shutdown();
        }
    }

    public Component formatAutoFishMessage(String key) {
        String prefix = getConfig().getString("autofish.messages.prefix", "");
        String msg = getConfig().getString("autofish.messages." + key, "");
        return MINI_MESSAGE.deserialize(prefix + msg);
    }

    public int getBaitCostForRod(ItemStack rod) {
        if (!getConfig().getBoolean("settings.consume-bait-on-cast", true)) {
            return 0;
        }
        int tier = detectRodTier(rod);
        int defaultCost = switch (tier) {
            case 2 -> 2;
            case 3 -> 3;
            case 4 -> 4;
            default -> 1;
        };

        if (getConfig().isSet("settings.bait-cost-by-rod-tier." + tier)) {
            return Math.max(0, getConfig().getInt("settings.bait-cost-by-rod-tier." + tier, defaultCost));
        }
        if (getConfig().isSet("rods." + tier + ".bait-cost")) {
            return Math.max(0, getConfig().getInt("rods." + tier + ".bait-cost", defaultCost));
        }
        return defaultCost;
    }

    public int detectRodTier(ItemStack rod) {
        if (rod == null || rod.getType() != Material.FISHING_ROD) {
            return 1;
        }
        ItemMeta meta = rod.getItemMeta();
        if (meta == null) {
            return 1;
        }

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        Integer storedTier = pdc.get(rodTierKey, PersistentDataType.INTEGER);
        if (storedTier != null && storedTier >= 1 && storedTier <= 4) {
            return storedTier;
        }

        String plainName = meta.hasDisplayName()
                ? PlainTextComponentSerializer.plainText().serialize(meta.displayName()).toLowerCase()
                : "";
        List<Component> lore = meta.lore();
        String joinedLore = "";
        if (lore != null && !lore.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (Component line : lore) {
                sb.append(PlainTextComponentSerializer.plainText().serialize(line).toLowerCase()).append(" ");
            }
            joinedLore = sb.toString();
        }

        if (plainName.contains("mythical") || joinedLore.contains("tier 4") || joinedLore.contains("ᴛɪᴇʀ 4")) {
            return 4;
        }
        if (plainName.contains("berlian") || joinedLore.contains("tier 3") || joinedLore.contains("ᴛɪᴇʀ 3")) {
            return 3;
        }
        if (plainName.contains("besi") || joinedLore.contains("tier 2") || joinedLore.contains("ᴛɪᴇʀ 2")) {
            return 2;
        }
        return 1;
    }

    public boolean isBaitItem(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR || stack.getAmount() <= 0) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta != null && meta.getPersistentDataContainer().has(baitKey, PersistentDataType.BYTE)) {
            return true;
        }
        if (meta != null && meta.hasDisplayName()) {
            String plain = PlainTextComponentSerializer.plainText().serialize(meta.displayName()).toLowerCase();
            return plain.contains("umpan") || plain.contains("bait");
        }
        return false;
    }

    public int countTotalBait(Player player) {
        int total = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (isBaitItem(item)) {
                total += item.getAmount();
            }
        }
        ItemStack offhand = player.getInventory().getItemInOffHand();
        if (isBaitItem(offhand)) {
            total += offhand.getAmount();
        }
        return total;
    }

    public boolean consumeBait(Player player, int amount) {
        if (amount <= 0) {
            return true;
        }
        if (countTotalBait(player) < amount) {
            return false;
        }

        int remaining = amount;

        ItemStack offhand = player.getInventory().getItemInOffHand();
        if (isBaitItem(offhand)) {
            int take = Math.min(remaining, offhand.getAmount());
            offhand.setAmount(offhand.getAmount() - take);
            remaining -= take;
        }

        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length && remaining > 0; i++) {
            ItemStack item = contents[i];
            if (isBaitItem(item)) {
                int take = Math.min(remaining, item.getAmount());
                int newAmount = item.getAmount() - take;
                if (newAmount <= 0) {
                    contents[i] = null;
                } else {
                    item.setAmount(newAmount);
                }
                remaining -= take;
            }
        }
        player.getInventory().setContents(contents);
        return remaining == 0;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerFishCast(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.FISHING) {
            return;
        }

        Player player = event.getPlayer();
        EquipmentSlot hand = event.getHand() != null ? event.getHand() : EquipmentSlot.HAND;
        ItemStack rod = (hand == EquipmentSlot.OFF_HAND)
                ? player.getInventory().getItemInOffHand()
                : player.getInventory().getItemInMainHand();

        int tier = detectRodTier(rod);
        int baitNeeded = getBaitCostForRod(rod);
        if (baitNeeded <= 0) {
            return;
        }

        int currentBait = countTotalBait(player);
        if (currentBait < baitNeeded) {
            event.setCancelled(true);
            player.sendMessage(MINI_MESSAGE.deserialize(
                    "<red>Umpan tidak cukup! Pancing Tier " + tier + " membutuhkan <yellow>" + baitNeeded + "</yellow> umpan (kamu punya <white>" + currentBait + "</white>).</red>"
            ));
            return;
        }

        boolean consumed = consumeBait(player, baitNeeded);
        if (!consumed) {
            event.setCancelled(true);
            player.sendMessage(MINI_MESSAGE.deserialize("<red>Gagal mengurangi umpan untuk Pancing Tier " + tier + ".</red>"));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("fishauto")) {
            return false;
        }

        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("javrockfish.admin")) {
                sender.sendMessage(formatAutoFishMessage("no-permission"));
                return true;
            }
            reloadConfig();
            sender.sendMessage(formatAutoFishMessage("reloaded"));
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage(formatAutoFishMessage("player-only"));
            return true;
        }

        if (!player.hasPermission("javrockfish.autofish")) {
            player.sendMessage(formatAutoFishMessage("no-permission"));
            return true;
        }

        if (args.length == 0) {
            autoFishManager.toggle(player);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "on" -> autoFishManager.setEnabled(player, true);
            case "off" -> autoFishManager.setEnabled(player, false);
            default -> player.sendMessage(formatAutoFishMessage("usage"));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("on", "off"));
            if (sender.hasPermission("javrockfish.admin")) {
                options.add("reload");
            }
            String input = args[0].toLowerCase();
            options.removeIf(opt -> !opt.startsWith(input));
            return options;
        }
        return List.of();
    }
}

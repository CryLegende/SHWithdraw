package org.Cry_Legende.sHWithdraw;

import io.papermc.paper.event.player.PlayerPurchaseEvent;
import net.milkbowl.vault.economy.Economy;
import org.Cry_Legende.sHWithdraw.utils.ActionLog;
import org.bukkit.Bukkit;
import org.bukkit.block.Crafter;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.ThrownExpBottle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.ExpBottleEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.StringUtil;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class SHWithdraw extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final String BYPASS = "shwithdraw.bypass";
    private static final String ADMIN_PREFIX = "shwithdraw.admin.";
    // Sous-commandes d'administration, dans l'ordre de la ligne d'usage
    private static final List<String> ADMIN_SUBCOMMANDS = List.of("givecashnote", "givecashnoteall", "givexpbottle",
        "givexpbottleall", "info", "reload");
    // Anciens noms acceptés
    private static final Map<String, String> ADMIN_ALIASES = Map.of("givenote", "givecashnote", "givexpb", "givexpbottle",
        "givexpball", "givexpbottleall");
    // Valeurs de logs.<objet>.<clé> quand elles manquent dans config.yml
    private static final Map<String, String> LOG_DEFAULTS = Map.of(
        "cheque.fichier", "cheques",
        "cheque.creation", "%player% -> crée %count% x chèque de %amount% SHCoins (%total% SHCoins retirés, taxe %tax% SHCoins)",
        "cheque.encaissement", "%player% -> encaisse un chèque de %amount% SHCoins",
        "cheque.don", "%sender% -> donne %count% x chèque de %amount% SHCoins à %player%",
        "bouteille.fichier", "bouteilles-exp",
        "bouteille.creation", "%player% -> crée %count% x bouteille d'EXP de %amount% EXP (%total% EXP retirés, taxe %tax% EXP)",
        "bouteille.encaissement", "%player% -> utilise une bouteille d'EXP de %amount% EXP",
        "bouteille.don", "%sender% -> donne %count% x bouteille d'EXP de %amount% EXP à %player%");

    private final NoteType cash = new NoteType("cheque", "shwithdraw.cheque", "Fait par:");
    private final NoteType xp = new NoteType("bouteille", "shwithdraw.xpbottle", "Enchanteur:");
    // Le clic droit arrive parfois deux fois (main + seconde main) : un encaissement par clic
    private final Set<UUID> redeemDelay = new HashSet<>();
    private Economy economy;
    private ConversionObjets conversion;
    private volatile YamlConfiguration messages;
    private volatile YamlConfiguration config = new YamlConfiguration();
    private boolean dropOnFloor;
    private boolean wholeAmounts;
    private boolean blockCrafts;
    private boolean blockVillagers;

    @Override
    public void onEnable() {
        loadSettings();
        RegisteredServiceProvider<Economy> provider = getServer().getServicesManager().getRegistration(Economy.class);
        if (provider == null) {
            getLogger().severe("Aucune économie Vault trouvée, le plugin se désactive.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        economy = provider.getProvider();
        getServer().getPluginManager().registerEvents(this, this);
        for (String name : List.of("cheque", "xpbottle", "shwithdraw")) {
            getCommand(name).setExecutor(this);
            getCommand(name).setTabCompleter(this);
        }
        // Chèques et bouteilles d'un format plus ancien : remplacés par l'objet actuel, ils s'empilent avec les nouveaux
        conversion = new ConversionObjets(this, List.of(cash.material, xp.material), (objet, porteur) -> convertir(objet));
    }

    @Override
    public void onDisable() {
        if (conversion != null) {
            conversion.arreter();
        }
    }

    private void loadSettings() {
        config = load("config.yml");
        messages = load("messages.yml");
        applyConfig();
    }

    /**
     * Fichier du dossier du plugin, complété par les options nouvelles du jar ; une clé absente reprend la valeur du
     * jar. Illisible au démarrage : les valeurs du jar s'appliquent et l'erreur est écrite dans la console.
     */
    private YamlConfiguration load(String name) {
        try {
            return FichierConfig.charger(this, name);
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().warning(name + " illisible, valeurs du jar utilisées : " + e.getMessage());
            YamlConfiguration empty = new YamlConfiguration();
            try (InputStream in = getResource(name)) {
                if (in != null) {
                    empty.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
                }
            } catch (IOException jar) {
                getLogger().warning(name + " du jar illisible : " + jar.getMessage());
            }
            return empty;
        }
    }

    private void applyConfig() {
        dropOnFloor = config.getBoolean("deposer-au-sol", true);
        wholeAmounts = config.getBoolean("montants-entiers", true);
        blockCrafts = config.getBoolean("bloquer-crafts", true);
        blockVillagers = config.getBoolean("bloquer-villageois", true);
        cash.load(config.getConfigurationSection("cheque"));
        xp.load(config.getConfigurationSection("bouteille"));
    }

    /**
     * Relit config.yml et messages.yml. Un fichier illisible laisse tout en l'état : l'erreur (fichier, ligne,
     * problème) est donnée à l'expéditeur et à la console.
     */
    private void reloadFiles(CommandSender sender) {
        YamlConfiguration loadedConfig;
        YamlConfiguration loadedMessages;
        try {
            ReloadException.read(new File(getDataFolder(), "config.yml"));
            ReloadException.read(new File(getDataFolder(), "messages.yml"));
            loadedConfig = completed("config.yml");
            loadedMessages = completed("messages.yml");
        } catch (ReloadException e) {
            getLogger().warning("Rechargement refusé, ancienne configuration conservée : " + e.getMessage());
            msg(sender, "reload-failed", "%file%", e.file(), "%line%", e.line(), "%error%", e.problem());
            return;
        }
        config = loadedConfig;
        messages = loadedMessages;
        applyConfig();
        msg(sender, "recharge");
    }

    /** Fichier relu et complété par les options nouvelles du jar, pour /shwithdraw reload. */
    private YamlConfiguration completed(String name) throws ReloadException {
        try {
            return FichierConfig.charger(this, name);
        } catch (IOException | InvalidConfigurationException e) {
            throw new ReloadException(name, 0, String.valueOf(e.getMessage()));
        }
    }

    // ------------------------------------------------------------------ retrait (/cheque, /xpbottle)

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("shwithdraw")) {
            return onAdmin(sender, args);
        }
        if (!(sender instanceof Player player)) {
            msg(sender, "console");
            return true;
        }
        NoteType type = command.getName().equals("cheque") ? cash : xp;
        if (!player.hasPermission(type.permission + ".withdraw")) {
            msg(player, "pas-de-permission");
            return true;
        }
        double balance = balance(type, player);
        if (args.length == 0) {
            msg(player, type.id + ".aide", "%balance%", type.format(balance));
            return true;
        }

        int count = 1;
        if (args.length >= 2) {
            Integer parsed = parseInt(args[1]);
            if (parsed == null) {
                msg(player, "pas-un-nombre", "%amount%", args[1]);
                return true;
            }
            count = parsed;
            if (count < 1 || count > type.maxPerCommand) {
                msg(player, "max-par-commande", "%stack%", String.valueOf(type.maxPerCommand));
                return true;
            }
        }

        String raw = args[0].toLowerCase(Locale.ROOT);
        double amount;
        if (raw.equals("all")) {
            if (!player.hasPermission(type.permission + ".withdraw.all")) {
                msg(player, "pas-de-permission");
                return true;
            }
            amount = balance / count;
        } else if (type == xp && raw.endsWith("l") && parseInt(raw.substring(0, raw.length() - 1)) != null) {
            // "/xpbottle 10l" : l'EXP des 10 derniers niveaux du joueur
            int levels = parseInt(raw.substring(0, raw.length() - 1));
            if (levels < 1 || levels > player.getLevel()) {
                msg(player, "bouteille.pas-assez-niveaux");
                return true;
            }
            amount = xpAtLevel(player.getLevel()) - xpAtLevel(player.getLevel() - levels);
        } else {
            try {
                amount = Double.parseDouble(raw.replace(',', '.'));
            } catch (NumberFormatException e) {
                msg(player, "pas-un-nombre", "%amount%", args[0]);
                return true;
            }
        }
        if (type == xp || wholeAmounts) {
            amount = Math.floor(amount);
        }

        boolean bypass = player.hasPermission(BYPASS);
        if (amount <= 0 || (!bypass && amount < type.min)) {
            msg(player, type.id + ".min", "%min-amount%", type.format(type.min));
            return true;
        }
        if (!bypass && amount > type.max) {
            msg(player, type.id + ".max", "%max-amount%", type.format(type.max));
            return true;
        }
        double total = amount * count;
        if (balance < total) {
            msg(player, type.id + ".pas-assez", "%balance%", type.format(balance), "%taken-amount%", type.format(total));
            return true;
        }
        if (!dropOnFloor && player.getInventory().firstEmpty() == -1) {
            msg(player, "inventaire-plein");
            return true;
        }

        if (type == cash) {
            if (!economy.withdrawPlayer(player, total).transactionSuccess()) {
                msg(player, "cheque.echec");
                return true;
            }
        } else {
            setTotalXp(player, totalXp(player) - (int) total);
        }

        // La taxe est retirée de la valeur de l'objet, pas du solde
        double tax = bypass ? 0 : amount * type.taxPercent / 100;
        if (tax > 0) {
            msg(player, type.id + ".taxe", "%tax%", type.format(tax * count));
        }
        give(player, type.create(amount - tax, count, player.getName()));
        log(type, "creation", "%player%", player.getName(), "%count%", String.valueOf(count),
            "%amount%", type.format(amount - tax), "%total%", type.format(total), "%tax%", type.format(tax * count));
        msg(player, type.id + ".creation", "%taken-amount%", type.format(total), "%balance%", type.format(balance(type, player)));
        sound(player, type.soundCreate, type.soundCreateVolume, type.soundCreatePitch);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equals("shwithdraw")) {
            List<String> allowed = allowedAdmin(sender);
            if (args.length == 1) {
                return StringUtil.copyPartialMatches(args[0], allowed, new ArrayList<>());
            }
            String sub = ADMIN_ALIASES.getOrDefault(args[0].toLowerCase(Locale.ROOT), args[0].toLowerCase(Locale.ROOT));
            boolean needsPlayer = sub.equals("givecashnote") || sub.equals("givexpbottle");
            return args.length == 2 && needsPlayer && allowed.contains(sub) ? null : List.of();
        }
        if (args.length == 1) {
            return StringUtil.copyPartialMatches(args[0], List.of("all"), new ArrayList<>());
        }
        return List.of();
    }

    // ------------------------------------------------------------------ administration (/shwithdraw)

    /** Sous-commandes de /shwithdraw que l'expéditeur a le droit d'utiliser. */
    private static List<String> allowedAdmin(CommandSender sender) {
        List<String> allowed = new ArrayList<>();
        for (String sub : ADMIN_SUBCOMMANDS) {
            if (sender.hasPermission(ADMIN_PREFIX + sub)) {
                allowed.add(sub);
            }
        }
        return allowed;
    }

    private boolean onAdmin(CommandSender sender, String[] args) {
        List<String> allowed = allowedAdmin(sender);
        if (allowed.isEmpty()) {
            msg(sender, "pas-de-permission");
            return true;
        }
        String typed = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        String sub = ADMIN_ALIASES.getOrDefault(typed, typed);
        if (!ADMIN_SUBCOMMANDS.contains(sub)) {
            msg(sender, "usage-line", "%commands%", String.join("|", allowed));
            return true;
        }
        if (!allowed.contains(sub)) {
            msg(sender, "pas-de-permission");
            return true;
        }
        switch (sub) {
            case "reload" -> reloadFiles(sender);
            case "info" -> info(sender);
            case "givecashnote" -> give(sender, cash, args, false);
            case "givecashnoteall" -> give(sender, cash, args, true);
            case "givexpbottle" -> give(sender, xp, args, false);
            default -> give(sender, xp, args, true);
        }
        return true;
    }

    /** Objet tenu en main : type et valeur réellement stockée (celle qui sera encaissée). */
    private void info(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            msg(sender, "console");
            return;
        }
        ItemStack item = player.getInventory().getItemInMainHand();
        NoteType type = typeOf(item);
        if (type == null) {
            msg(player, "info-none");
            return;
        }
        msg(player, "info", "%type%", text(type.id + ".info-type"),
            "%amount%", type.format(type.read(item)), "%unit%", text(type.id + ".info-unite"),
            "%count%", String.valueOf(item.getAmount()));
    }

    /**
     * givecashnote &lt;joueur&gt; &lt;montant&gt; [nombre] [signataire] ; les variantes "all" n'ont pas de joueur.
     */
    private void give(CommandSender sender, NoteType type, String[] args, boolean all) {
        int first = all ? 1 : 2;
        if (args.length <= first) {
            msg(sender, "usage-give" + (type == cash ? "cashnote" : "xpbottle") + (all ? "all" : ""));
            return;
        }
        List<Player> targets = new ArrayList<>();
        if (all) {
            targets.addAll(Bukkit.getOnlinePlayers());
        } else {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                msg(sender, "joueur-introuvable", "%player%", args[1]);
                return;
            }
            targets.add(target);
        }
        double amount;
        try {
            amount = Double.parseDouble(args[first].replace(',', '.'));
        } catch (NumberFormatException e) {
            msg(sender, "pas-un-nombre", "%amount%", args[first]);
            return;
        }
        if (type == xp) {
            amount = Math.floor(amount);
        }
        Integer count = args.length > first + 1 ? parseInt(args[first + 1]) : Integer.valueOf(1);
        if (amount <= 0 || count == null || count < 1) {
            msg(sender, "pas-un-nombre", "%amount%", args.length > first + 1 ? args[first + 1] : args[first]);
            return;
        }
        String signer = args.length > first + 2 ? args[first + 2] : null;
        String noteAmount = count > 1 ? text("quantite").replace("%count%", String.valueOf(count)) : "";
        for (Player target : targets) {
            give(target, type.create(amount, count, signer));
            log(type, "don", "%sender%", sender.getName(), "%player%", target.getName(),
                "%count%", String.valueOf(count), "%amount%", type.format(amount));
            msg(target, type.id + (all ? ".donne-a-tous" : ".recu"), "%received-amount%", type.format(amount), "%note-amount%", noteAmount);
        }
        if (sender instanceof Player && !all) {
            msg(sender, "admin-donne", "%player%", targets.get(0).getName(), "%received-amount%", type.format(amount), "%note-amount%", noteAmount);
        }
    }

    // ------------------------------------------------------------------ encaissement

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack item = event.getItem();
        NoteType type = typeOf(item);
        if (type == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!player.hasPermission(type.permission + ".redeem")) {
            msg(player, "pas-de-permission");
            return;
        }
        UUID uuid = player.getUniqueId();
        if (!redeemDelay.add(uuid)) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(this, () -> redeemDelay.remove(uuid), 4L);

        double value = type.read(item);
        EquipmentSlot hand = event.getHand() == null ? EquipmentSlot.HAND : event.getHand();
        ItemStack single = item.asOne();
        // On retire l'objet avant de créditer : impossible d'encaisser deux fois le même
        if (item.getAmount() > 1) {
            item.setAmount(item.getAmount() - 1);
            player.getInventory().setItem(hand, item);
        } else {
            player.getInventory().setItem(hand, null);
        }

        if (type == xp && !xp.autoCollect) {
            // Bouteille lancée : l'EXP est fixée à l'impact (onBottle)
            ThrownExpBottle bottle = player.launchProjectile(ThrownExpBottle.class);
            bottle.setItem(single);
            log(type, "encaissement", "%player%", player.getName(), "%amount%", type.format(value));
            return;
        }
        if (type == cash) {
            if (economy.depositPlayer(player, value).transactionSuccess()) {
                log(type, "encaissement", "%player%", player.getName(), "%amount%", type.format(value));
            }
        } else {
            setTotalXp(player, totalXp(player) + (int) value);
            log(type, "encaissement", "%player%", player.getName(), "%amount%", type.format(value));
        }
        msg(player, type.id + ".encaissement", "%received-amount%", type.format(value), "%balance%", type.format(balance(type, player)));
        sound(player, type.soundRedeem, type.soundRedeemVolume, type.soundRedeemPitch);
    }

    /**
     * Bouteilles lancées par un joueur ou par un distributeur : l'EXP vaut la valeur de la bouteille.
     */
    @EventHandler
    public void onBottle(ExpBottleEvent event) {
        double value = xp.read(event.getEntity().getItem());
        if (value >= 0) {
            event.setExperience((int) value);
        }
    }

    // ------------------------------------------------------------------ protections

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        if (blockCrafts && containsNote(event.getInventory().getMatrix())) {
            event.getInventory().setResult(null);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCrafter(CrafterCraftEvent event) {
        if (blockCrafts && event.getBlock().getState(false) instanceof Crafter crafter
            && containsNote(crafter.getInventory().getContents())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPurchase(PlayerPurchaseEvent event) {
        if (blockVillagers && event.getPlayer().getOpenInventory().getTopInventory() instanceof MerchantInventory merchant
            && (typeOf(merchant.getItem(0)) != null || typeOf(merchant.getItem(1)) != null)) {
            event.setCancelled(true);
            msg(event.getPlayer(), "craft-bloque");
        }
    }

    private boolean containsNote(ItemStack[] items) {
        for (ItemStack item : items) {
            if (typeOf(item) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Objet actuel d'un chèque ou d'une bouteille d'un autre format : même valeur (celle de la clé NBT, la seule qui
     * compte à l'encaissement) et même signataire s'il en a un. null pour tout le reste, objet déjà à jour compris.
     */
    private ItemStack convertir(ItemStack item) {
        NoteType type = typeOf(item);
        if (type == null) {
            return null;
        }
        double value = type.read(item);
        ItemStack result = refait(type, value, item);
        // La valeur ne change jamais, et l'objet refait ne doit plus changer : sinon il serait refait à chaque passage
        if (result == null || Double.compare(type.read(result), value) != 0 || refait(type, value, result) != null) {
            return null;
        }
        return result;
    }

    /** Objet que le plugin fabrique aujourd'hui pour cette valeur et ce signataire ; null si l'objet donné est déjà celui-là. */
    private static ItemStack refait(NoteType type, double value, ItemStack item) {
        List<String> signers = new ArrayList<>(type.signataires(item));
        if (signers.isEmpty()) {
            // Sans signataire reconnu, l'objet est refait sans signataire : on n'en invente jamais un
            signers.add(null);
        }
        ItemStack first = null;
        for (String signer : signers) {
            ItemStack current = type.create(value, 1, signer);
            if (current.isSimilar(item)) {
                return null;
            }
            if (first == null) {
                first = current;
            }
        }
        return first;
    }

    private NoteType typeOf(ItemStack item) {
        if (cash.read(item) >= 0) {
            return cash;
        }
        return xp.read(item) >= 0 ? xp : null;
    }

    // ------------------------------------------------------------------ utilitaires

    private double balance(NoteType type, Player player) {
        return type == cash ? economy.getBalance(player) : totalXp(player);
    }

    private void give(Player player, ItemStack item) {
        Dons.donner(player, item);
    }

    private void sound(Player player, String sound, float volume, float pitch) {
        if (sound != null && !sound.isBlank() && !sound.trim().equalsIgnoreCase("none")) {
            player.playSound(player.getLocation(), sound.trim(), volume, pitch);
        }
    }

    /** Texte de messages.yml, sinon celui du jar, sinon vide. */
    private String text(String key) {
        String text = messages.getString(key);
        return text == null ? "" : text;
    }

    private void msg(CommandSender sender, String key, String... replacements) {
        String message = text(key);
        if (message.isEmpty()) {
            return;
        }
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            message = message.replace(replacements[i], replacements[i + 1]);
        }
        for (String line : message.split("\n")) {
            sender.sendMessage(NoteType.color(line));
        }
    }

    /** Écrit dans SHLogs la ligne logs.&lt;objet&gt;.&lt;clé&gt; dont les variables sont remplacées. */
    private void log(NoteType type, String key, String... replacements) {
        String path = "logs." + type.id + ".";
        String line = config.getString(path + key, LOG_DEFAULTS.get(type.id + "." + key));
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            line = line.replace(replacements[i], replacements[i + 1]);
        }
        ActionLog.write(this, config.getString(path + "fichier", LOG_DEFAULTS.get(type.id + ".fichier")), line);
    }

    private static Integer parseInt(String raw) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // EXP totale d'un niveau (formules vanilla)
    static int xpAtLevel(int level) {
        if (level <= 16) {
            return level * level + 6 * level;
        }
        if (level <= 31) {
            return (int) (2.5 * level * level - 40.5 * level + 360);
        }
        return (int) (4.5 * level * level - 162.5 * level + 2220);
    }

    static int xpToNextLevel(int level) {
        if (level <= 15) {
            return 2 * level + 7;
        }
        if (level <= 30) {
            return 5 * level - 38;
        }
        return 9 * level - 158;
    }

    static int totalXp(Player player) {
        return xpAtLevel(player.getLevel()) + Math.round(player.getExp() * xpToNextLevel(player.getLevel()));
    }

    static void setTotalXp(Player player, int total) {
        player.setExp(0);
        player.setLevel(0);
        player.setTotalExperience(0);
        player.giveExp(Math.max(0, total));
    }
}

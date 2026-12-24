package org.Cry_Legende.sHWithdraw;

import io.papermc.paper.event.player.PlayerPurchaseEvent;
import net.milkbowl.vault.economy.Economy;
import org.Cry_Legende.sHWithdraw.utils.ActionLog;
import org.Cry_Legende.socle.ConversionObjets;
import org.Cry_Legende.socle.DialogBlindness;
import org.Cry_Legende.socle.Dons;
import org.Cry_Legende.socle.FichierConfig;
import org.Cry_Legende.socle.Socle;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Crafter;
import org.bukkit.block.EnderChest;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.ThrownExpBottle;
import org.bukkit.event.Event;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public class SHWithdraw extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final String BYPASS = "shwithdraw.bypass";
    private static final String ADMIN_PREFIX = "shwithdraw.admin.";
    // Plus grand montant qui se lit : au-delà, l'écriture est une erreur
    private static final long MONTANT_MAX = 1_000_000_000_000L;
    // Sous-commandes d'administration, dans l'ordre de la ligne d'usage
    private static final List<String> ADMIN_SUBCOMMANDS = List.of("givecashnote", "givecashnoteall", "givexpbottle",
        "givexpbottleall", "info", "reload");
    // Anciens noms acceptés
    private static final Map<String, String> ADMIN_ALIASES = Map.of("givenote", "givecashnote", "givexpb", "givexpbottle",
        "givexpball", "givexpbottleall");
    // Valeurs de logs.<objet>.<clé> quand elles manquent dans config.yml
    private static final Map<String, String> LOG_DEFAULTS = Map.ofEntries(
        Map.entry("cheque.fichier", "cheques"),
        Map.entry("cheque.creation", "%player% -> crée %count% x chèque de %amount% SHCoins (%total% SHCoins retirés, taxe %tax% SHCoins)"),
        Map.entry("cheque.encaissement", "%player% -> encaisse un chèque de %amount% SHCoins"),
        Map.entry("cheque.encaissement-pile", "%player% -> encaisse %count% x chèque de %amount% SHCoins (%total% SHCoins)"),
        Map.entry("cheque.don", "%sender% -> donne %count% x chèque de %amount% SHCoins à %player%"),
        Map.entry("bouteille.fichier", "bouteilles-exp"),
        Map.entry("bouteille.creation", "%player% -> crée %count% x bouteille d'EXP de %amount% EXP (%total% EXP retirés, taxe %tax% EXP)"),
        Map.entry("bouteille.encaissement", "%player% -> utilise une bouteille d'EXP de %amount% EXP"),
        Map.entry("bouteille.encaissement-pile", "%player% -> utilise %count% x bouteille d'EXP de %amount% EXP (%total% EXP)"),
        Map.entry("bouteille.don", "%sender% -> donne %count% x bouteille d'EXP de %amount% EXP à %player%"),
        Map.entry("bouteille.boire-tout", "%player% -> boit %count% bouteille(s) d'EXP d'un coup (%amount% EXP)"));

    private final NoteType cash = new NoteType("cheque", "shwithdraw.cheque", "Fait par:");
    private final NoteType xp = new NoteType("bouteille", "shwithdraw.xpbottle", "Enchanteur:");
    // Le clic droit arrive parfois deux fois (main + seconde main) : un encaissement par clic. Les clics arrivent sur
    // plusieurs fils (régions) : ensemble partagé sûr.
    private final Set<UUID> redeemDelay = ConcurrentHashMap.newKeySet();
    private Economy economy;
    private ConversionObjets conversion;
    private volatile YamlConfiguration messages;
    private volatile YamlConfiguration config = new YamlConfiguration();
    // Derniers montants de chèque choisis par chaque joueur, proposés dans la fenêtre de /cheque
    private MontantsRecents recents;
    private int recentsMax;
    private boolean dropOnFloor;
    private boolean wholeAmounts;
    private boolean blockCrafts;
    private boolean blockVillagers;
    // Menu de /exp
    private MenuExp menu;
    private Dialogues dialogues;
    private DialogBlindness aveuglement;
    private volatile boolean dialoguesActifs = true;
    private volatile int protocoleMin = 771;
    private volatile boolean aveugler = true;
    private volatile long referenceBouteille = 1000;
    private volatile MenuExp.Son sonClic = new MenuExp.Son("item.book.page_turn", 0.8f, 1f);
    private volatile MenuExp.Son sonErreur = new MenuExp.Son("block.note_block.bass", 0.8f, 0.7f);

    @Override
    public void onEnable() {
        Socle.demarrer(this);
        loadSettings();
        RegisteredServiceProvider<Economy> provider = getServer().getServicesManager().getRegistration(Economy.class);
        if (provider == null) {
            getLogger().severe("Aucune économie Vault trouvée, le plugin se désactive.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        economy = provider.getProvider();
        recents = new MontantsRecents(new NamespacedKey(this, "cheques_recents"));
        getServer().getPluginManager().registerEvents(this, this);
        for (String name : List.of("cheque", "xpbottle", "shwithdraw")) {
            getCommand(name).setExecutor(this);
            getCommand(name).setTabCompleter(this);
        }
        // Menu de /exp : /exp et /xp seules l'ouvrent, le reste part à EssentialsX
        aveuglement = new DialogBlindness(this, aveugler);
        dialogues = new Dialogues(this, aveuglement);
        menu = new MenuExp(this, loadMenus());
        getServer().getPluginManager().registerEvents(dialogues, this);
        getServer().getPluginManager().registerEvents(menu, this);
        CommandeExp exp = new CommandeExp(this);
        for (String name : List.of("exp", "xp")) {
            getCommand(name).setExecutor(exp);
            getCommand(name).setTabCompleter(exp);
        }
        // Chèques et bouteilles d'un format plus ancien : remplacés par l'objet actuel, ils s'empilent avec les nouveaux
        conversion = new ConversionObjets(this, List.of(cash.material, xp.material), (objet, porteur) -> convertir(objet));
    }

    @Override
    public void onDisable() {
        if (conversion != null) {
            conversion.arreter();
        }
        if (menu != null) {
            menu.fermerTout();
        }
        if (dialogues != null) {
            dialogues.vider();
        }
        if (aveuglement != null) {
            aveuglement.shutdown();
        }
    }

    private void loadSettings() {
        config = load("config.yml");
        messages = load("messages.yml");
        applyConfig();
    }

    /** menus.yml du dossier du plugin (créé depuis le jar s'il manque, jamais complété : c'est un fichier de contenu). */
    private YamlConfiguration loadMenus() {
        File file = new File(getDataFolder(), "menus.yml");
        if (!file.exists()) {
            saveResource("menus.yml", false);
        }
        YamlConfiguration menus = new YamlConfiguration();
        try {
            menus.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().warning("menus.yml illisible, menu du jar utilisé : " + e.getMessage());
            try (InputStream in = getResource("menus.yml")) {
                if (in != null) {
                    menus = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
                }
            } catch (IOException jar) {
                getLogger().warning("menus.yml du jar illisible : " + jar.getMessage());
            }
        }
        return menus;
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
        recentsMax = Math.max(0, Math.min(9, config.getInt("cheque.montants-recents", 3)));
        referenceBouteille = Math.max(1, config.getLong("menu.bouteille-exemple", 1000));
        sonClic = MenuExp.Son.lire(config.getConfigurationSection("menu.sons.clic"), "item.book.page_turn", 0.8f, 1f);
        sonErreur = MenuExp.Son.lire(config.getConfigurationSection("menu.sons.erreur"), "block.note_block.bass", 0.8f, 0.7f);
        dialoguesActifs = config.getBoolean("dialogues.actif", true);
        protocoleMin = config.getInt("dialogues.min-protocol", 771);
        aveugler = config.getBoolean("dialogues.aveugler-pendant-dialogues", true);
        if (aveuglement != null) {
            aveuglement.setEnabled(aveugler);
        }
    }

    /**
     * Relit config.yml et messages.yml. Un fichier illisible laisse tout en l'état : l'erreur (fichier, ligne,
     * problème) est donnée à l'expéditeur et à la console.
     */
    private void reloadFiles(CommandSender sender) {
        YamlConfiguration loadedConfig;
        YamlConfiguration loadedMessages;
        YamlConfiguration loadedMenus;
        try {
            ReloadException.read(new File(getDataFolder(), "config.yml"));
            ReloadException.read(new File(getDataFolder(), "messages.yml"));
            File menusFile = new File(getDataFolder(), "menus.yml");
            if (menusFile.exists()) {
                ReloadException.read(menusFile);
            }
            loadedConfig = completed("config.yml");
            loadedMessages = completed("messages.yml");
            loadedMenus = loadMenus();
        } catch (ReloadException e) {
            getLogger().warning("Rechargement refusé, ancienne configuration conservée : " + e.getMessage());
            msg(sender, "reload-failed", "%file%", e.file(), "%line%", e.line(), "%error%", e.problem());
            return;
        }
        config = loadedConfig;
        messages = loadedMessages;
        applyConfig();
        menu.recharger(loadedMenus);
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
            if (type == cash && dialogues.possible(player)) {
                ouvrirCheque(player, null, null, null);
            } else {
                msg(player, type.id + ".aide", "%balance%", chiffre(type, balance));
            }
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
            amount = Experience.pointsDuNiveau(player.getLevel()) - Experience.pointsDuNiveau(player.getLevel() - levels);
        } else {
            // mêmes écritures que dans la fenêtre (50k, 1,5M, 500.000)
            Long points = type == xp || wholeAmounts ? Nombres.points(raw, MONTANT_MAX) : null;
            try {
                amount = points != null ? points : Double.parseDouble(raw.replace(',', '.'));
            } catch (NumberFormatException e) {
                msg(player, "pas-un-nombre", "%amount%", args[0]);
                return true;
            }
        }
        if (create(player, type, amount, count) && type == cash && !raw.equals("all")) {
            recents.noter(player, amount, recentsMax);
        }
        return true;
    }

    /**
     * Retire l'argent ou l'EXP puis donne les objets, après toutes les vérifications ; un refus est dit au joueur et rien ne
     * bouge. Vrai si c'est fait.
     */
    private boolean create(Player player, NoteType type, double wanted, int count) {
        double amount = type == xp || wholeAmounts ? Math.floor(wanted) : wanted;
        double balance = balance(type, player);
        boolean bypass = player.hasPermission(BYPASS);
        if (amount <= 0 || (!bypass && amount < type.min)) {
            msg(player, type.id + ".min", "%min-amount%", chiffre(type, type.min));
            return false;
        }
        if (!bypass && amount > type.max) {
            msg(player, type.id + ".max", "%max-amount%", chiffre(type, type.max));
            return false;
        }
        double total = amount * count;
        if (balance < total) {
            msg(player, type.id + ".pas-assez", "%balance%", chiffre(type, balance), "%taken-amount%", chiffre(type, total));
            return false;
        }
        if (!dropOnFloor && player.getInventory().firstEmpty() == -1) {
            msg(player, "inventaire-plein");
            return false;
        }

        // La taxe est retirée de la valeur de l'objet, pas du solde
        double tax = bypass ? 0 : amount * type.taxPercent / 100;
        // Les objets sont fabriqués avant tout retrait : s'ils ne peuvent pas l'être, le joueur n'a rien payé
        ItemStack notes = type.create(amount - tax, count, player.getName());
        if (type == cash) {
            if (!economy.withdrawPlayer(player, total).transactionSuccess()) {
                msg(player, "cheque.echec");
                return false;
            }
        } else {
            setTotalXp(player, totalXp(player) - (int) total);
        }
        if (tax > 0) {
            msg(player, type.id + ".taxe", "%tax%", chiffre(type, tax * count));
        }
        give(player, notes);
        log(type, "creation", "%player%", player.getName(), "%count%", String.valueOf(count),
            "%amount%", type.format(amount - tax), "%total%", type.format(total), "%tax%", type.format(tax * count));
        msg(player, type.id + ".creation", "%taken-amount%", chiffre(type, total), "%balance%", chiffre(type, balance(type, player)));
        sound(player, type.soundCreate, type.soundCreateVolume, type.soundCreatePitch);
        return true;
    }

    // ------------------------------------------------------------------ fenêtre de /cheque

    /**
     * Fenêtre « Faire un chèque » : le montant, le nombre, et un bouton par montant choisi récemment (de quoi le refaire d'un
     * clic). Erreur et valeurs déjà écrites quand elle revient après une saisie refusée.
     */
    private void ouvrirCheque(Player player, String erreur, String montant, String nombre) {
        boolean bypass = player.hasPermission(BYPASS);
        double taxe = bypass ? 0 : cash.taxPercent;
        String[] remplacements = {
            "%solde%", Nombres.montant(economy.getBalance(player)),
            "%taxe%", Nombres.montant(taxe)};
        List<String> lignes = new ArrayList<>();
        for (String l : lignes(taxe > 0 ? "cheque.dialogue.lignes" : "cheque.dialogue.lignes-sans-frais")) {
            lignes.add(remplacer(l, remplacements));
        }
        // ceux qui peuvent mettre tout leur argent en chèque le lisent dans le nom du champ
        String champ = player.hasPermission(cash.permission + ".withdraw.all") ? "champ-montant-tout" : "champ-montant";
        List<Long> proposes = new ArrayList<>();
        List<Dialogues.Choix> choix = new ArrayList<>();
        for (long m : recents.lire(player)) {
            // seulement ce que le joueur peut refaire tout de suite
            if (proposes.size() < recentsMax && refusCheque(player, m, 1) == null) {
                proposes.add(m);
                choix.add(new Dialogues.Choix(remplacer(text("cheque.dialogue.recent"), "%montant%", Nombres.entier(m)),
                    remplacer(text("cheque.dialogue.recent-infobulle"), "%montant%", Nombres.entier(m))));
            }
        }
        Dialogues.Ecran ecran = new Dialogues.Ecran(lignes, erreur,
            List.of(new Dialogues.Champ("montant", text("cheque.dialogue." + champ), montant == null ? "" : montant, 24),
                new Dialogues.Champ("nombre", text("cheque.dialogue.champ-nombre"), nombre == null ? "1" : nombre, 4)),
            text("cheque.dialogue.valider"), text("cheque.dialogue.annuler"), choix);
        dialogues.montrer(player, "cheque", ecran, (q, valide, v) -> {
            if (!valide) {
                dialogues.fermer(q);
                return;
            }
            String choisi = v.get(Dialogues.CHOIX);
            String texteMontant = choisi == null ? v.getOrDefault("montant", "").trim() : Nombres.entier(proposes.get(Integer.parseInt(choisi)));
            String texteNombre = v.getOrDefault("nombre", "").trim();
            String refus = chequeDepuisDialogue(q, texteMontant, texteNombre.isEmpty() ? "1" : texteNombre);
            if (refus != null) {
                sonErreur.jouer(q);
                ouvrirCheque(q, refus, texteMontant, texteNombre);
                return;
            }
            dialogues.fermer(q);
        });
    }

    /** Les chèques demandés dans la fenêtre. Rend null si c'est fait, sinon le texte de l'erreur à y montrer. */
    private String chequeDepuisDialogue(Player player, String montant, String nombreTexte) {
        if (!player.hasPermission(cash.permission + ".withdraw")) {
            return text("cheque.erreurs.permission");
        }
        Integer count = Nombres.compte(nombreTexte);
        if (count == null || count > cash.maxPerCommand) {
            return remplacer(text("cheque.erreurs.nombre"), "%max%", String.valueOf(cash.maxPerCommand));
        }
        boolean tout = montant.equalsIgnoreCase(text("cheque.dialogue.mot-tout")) || montant.equalsIgnoreCase("all");
        double amount;
        if (tout) {
            if (!player.hasPermission(cash.permission + ".withdraw.all")) {
                return text("cheque.erreurs.tout-interdit");
            }
            amount = economy.getBalance(player) / count;
            amount = wholeAmounts ? Math.floor(amount) : amount;
        } else {
            Long points = Nombres.points(montant, MONTANT_MAX);
            if (points == null) {
                return text("cheque.erreurs.montant");
            }
            amount = points;
        }
        String refus = refusCheque(player, amount, count);
        if (refus != null) {
            return refus;
        }
        // même chemin que la commande : tout y est revérifié
        if (create(player, cash, amount, count) && !tout) {
            recents.noter(player, amount, recentsMax);
        }
        return null;
    }

    /** Pourquoi ces chèques ne peuvent pas être faits maintenant (texte pour la fenêtre), ou null. */
    private String refusCheque(Player player, double amount, int count) {
        boolean bypass = player.hasPermission(BYPASS);
        if (amount <= 0 || (!bypass && amount < cash.min)) {
            return remplacer(text("cheque.erreurs.min"), "%min%", Nombres.montant(cash.min));
        }
        if (!bypass && amount > cash.max) {
            return remplacer(text("cheque.erreurs.max"), "%max%", Nombres.montant(cash.max));
        }
        double balance = economy.getBalance(player);
        if (amount * count > balance) {
            return remplacer(text("cheque.erreurs.pas-assez"), "%cout%", Nombres.montant(amount * count), "%solde%", Nombres.montant(balance));
        }
        if (!dropOnFloor && player.getInventory().firstEmpty() == -1) {
            return text("exp.erreurs.inventaire-plein");
        }
        return null;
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
            "%amount%", Nombres.montant(type.read(item)), "%unit%", text(type.id + ".info-unite"),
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
            msg(target, type.id + (all ? ".donne-a-tous" : ".recu"), "%received-amount%", chiffre(type, amount), "%note-amount%", noteAmount);
        }
        if (sender instanceof Player && !all) {
            msg(sender, "admin-donne", "%player%", targets.get(0).getName(), "%received-amount%", chiffre(type, amount), "%note-amount%", noteAmount);
        }
    }

    // ------------------------------------------------------------------ encaissement

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        NoteType type = typeOf(event.getItem());
        if (type == null) {
            return;
        }
        Player player = event.getPlayer();
        if (forContainer(event)) {
            event.setUseItemInHand(Event.Result.DENY);
            return;
        }
        event.setCancelled(true);
        if (!player.hasPermission(type.permission + ".redeem")) {
            msg(player, "pas-de-permission");
            return;
        }
        UUID uuid = player.getUniqueId();
        if (!redeemDelay.add(uuid)) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(this, () -> redeemDelay.remove(uuid), 4L);

        redeem(player, type, event.getHand() == null ? EquipmentSlot.HAND : event.getHand());
    }

    /**
     * Encaisse l'objet tenu : un seul, ou toute la pile si le joueur est accroupi. La main est relue ici, et les objets en
     * sortent avant que l'argent ou l'EXP soit donné : impossible d'encaisser deux fois le même.
     */
    private void redeem(Player player, NoteType type, EquipmentSlot hand) {
        ItemStack held = player.getInventory().getItem(hand);
        if (held == null || typeOf(held) != type) {
            // un autre plugin a changé la main pendant ce même clic
            return;
        }
        double value = type.read(held);
        boolean thrown = type == xp && !xp.autoCollect;
        int count = player.isSneaking() && !thrown ? held.getAmount() : 1;
        if (type == xp && !thrown && (int) value > 0) {
            // le jeu compte l'EXP totale sur un entier : au-delà, elle serait perdue
            count = (int) Math.min(count, (Integer.MAX_VALUE - (long) totalXp(player)) / (int) value);
            if (count < 1) {
                msg(player, "bouteille.trop");
                return;
            }
        }
        ItemStack taken = held.asQuantity(count);
        int left = held.getAmount() - count;
        player.getInventory().setItem(hand, left > 0 ? held.asQuantity(left) : null);

        if (thrown) {
            // Bouteille lancée : l'EXP est fixée à l'impact (onBottle)
            ThrownExpBottle bottle = player.launchProjectile(ThrownExpBottle.class);
            bottle.setItem(taken);
            log(type, "encaissement", "%player%", player.getName(), "%amount%", type.format(value));
            return;
        }
        double received;
        if (type == cash) {
            received = Nombres.total(value, count);
            if (!deposit(player, received)) {
                // l'économie a refusé : rien n'est payé, les chèques reviennent
                give(player, taken);
                msg(player, "cheque.echec");
                return;
            }
        } else {
            // une bouteille donne la partie entière de sa valeur : c'est elle qu'on annonce
            received = (double) (int) value * count;
            setTotalXp(player, totalXp(player) + (int) received);
        }
        boolean pile = count > 1;
        log(type, pile ? "encaissement-pile" : "encaissement", "%player%", player.getName(), "%amount%", type.format(value),
            "%count%", String.valueOf(count), "%total%", type.format(received));
        msg(player, type.id + (pile ? ".encaissement-pile" : ".encaissement"), "%received-amount%", chiffre(type, received),
            "%count%", Nombres.entier(count), "%balance%", chiffre(type, balance(type, player)));
        if (!pile && left > 0) {
            String astuce = text(type.id + ".astuce-pile");
            if (!astuce.isEmpty()) {
                player.sendActionBar(MenuExp.LEGACY.deserialize(astuce));
            }
        }
        sound(player, type.soundRedeem, type.soundRedeemVolume, type.soundRedeemPitch);
    }

    /** Verse l'argent ; faux si l'économie l'a refusé (rien n'est arrivé). */
    private boolean deposit(Player player, double amount) {
        double before = economy.getBalance(player);
        try {
            return economy.depositPlayer(player, amount).transactionSuccess();
        } catch (RuntimeException e) {
            // l'économie a levé une erreur : le solde dit si l'argent est arrivé
            boolean paid = economy.getBalance(player) >= before + amount - 0.005;
            getLogger().log(Level.SEVERE, "Encaissement d'un chèque de " + player.getName() + " en erreur ("
                + (paid ? "versé quand même" : "non versé, chèque rendu") + ")", e);
            return paid;
        }
    }

    /**
     * Coffre, tonneau, four, entonnoir, boîte de Shulker, coffre de l'End… sans s'accroupir : comme avec tout autre objet
     * en main, le clic est pour le bloc.
     */
    private static boolean forContainer(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null || event.getPlayer().isSneaking()) {
            return false;
        }
        BlockState state = block.getState(false);
        return state instanceof Container || state instanceof EnderChest;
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

    /** Montant d'un message : EXP en entier (« 1 000 »), SHCoins avec décimales s'il y en a (« 1 500,50 »). */
    private String chiffre(NoteType type, double value) {
        return type == xp ? Nombres.entier((long) value) : Nombres.montant(value);
    }

    // ------------------------------------------------------------------ menu de /exp

    MenuExp menu() {
        return menu;
    }

    Dialogues dialogues() {
        return dialogues;
    }

    boolean dialoguesActifs() {
        return dialoguesActifs;
    }

    int protocoleMin() {
        return protocoleMin;
    }

    MenuExp.Son sonClic() {
        return sonClic;
    }

    MenuExp.Son sonErreur() {
        return sonErreur;
    }

    boolean papi() {
        return getServer().getPluginManager().isPluginEnabled("PlaceholderAPI");
    }

    long referenceBouteille() {
        return referenceBouteille;
    }

    double minBouteille() {
        return xp.min;
    }

    double maxBouteille() {
        return xp.max;
    }

    /** Frais des bouteilles pour ce joueur, en % (0 avec shwithdraw.bypass). */
    double taxeBouteille(Player player) {
        return player.hasPermission(BYPASS) ? 0 : xp.taxPercent;
    }

    /** Texte brut de messages.yml (vide si absent). */
    String texte(String key) {
        return text(key);
    }

    /** Lignes de messages.yml (liste, ou un seul texte). */
    List<String> lignes(String key) {
        if (messages.isList(key)) {
            return messages.getStringList(key);
        }
        String t = messages.getString(key);
        return t == null || t.isEmpty() ? List.of() : List.of(t);
    }

    /** Envoie un message de messages.yml ; vide = muet. */
    void message(CommandSender sender, String key, String... replacements) {
        msg(sender, key, replacements);
    }

    static String remplacer(String text, String... replacements) {
        String t = text;
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            t = t.replace(replacements[i], replacements[i + 1]);
        }
        return t;
    }

    /** Bouteilles d'EXP de ce plugin dans l'inventaire du joueur : {nombre, EXP qu'elles donnent}. */
    long[] bouteillesPortees(Player player) {
        long count = 0;
        long exp = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            double value = xp.read(item);
            if (value >= 0) {
                count += item.getAmount();
                exp += (long) (int) value * item.getAmount();
            }
        }
        return new long[]{count, exp};
    }

    /** Boit d'un coup toutes les bouteilles d'EXP de ce plugin portées par le joueur (inventaire et seconde main). */
    void boireTout(Player player) {
        if (!player.hasPermission(xp.permission + ".redeem")) {
            msg(player, "pas-de-permission");
            sonErreur.jouer(player);
            return;
        }
        ItemStack[] contents = player.getInventory().getContents();
        long start = totalXp(player);
        long gain = 0;
        long count = 0;
        for (int i = 0; i < contents.length; i++) {
            double value = xp.read(contents[i]);
            if (value < 0) {
                continue;
            }
            long stack = (long) (int) value * contents[i].getAmount();
            if (start + gain + stack > Integer.MAX_VALUE) {
                break;
            }
            gain += stack;
            count += contents[i].getAmount();
            // retirées avant de créditer : impossible de boire deux fois la même
            player.getInventory().setItem(i, null);
        }
        if (count == 0) {
            msg(player, "exp.boire.aucune");
            sonErreur.jouer(player);
            return;
        }
        setTotalXp(player, (int) Math.min(Integer.MAX_VALUE, totalXp(player) + gain));
        log(xp, "boire-tout", "%player%", player.getName(), "%count%", String.valueOf(count), "%amount%", xp.format(gain));
        msg(player, count == 1 ? "exp.boire.une" : "exp.boire.plusieurs", "%count%", Nombres.entier(count),
            "%amount%", Nombres.entier(gain));
        sound(player, xp.soundRedeem, xp.soundRedeemVolume, xp.soundRedeemPitch);
    }

    /**
     * Mise en bouteille demandée dans le dialogue du menu. exp : EXP de chaque bouteille (« 1000 », « 1k »), « tout », ou
     * des niveaux (« 30 niveaux » : l'EXP de ces niveaux, frais compris, partagée entre les bouteilles). Rend null si c'est
     * fait, sinon le texte de l'erreur à montrer dans le dialogue.
     */
    String bouteillesDepuisDialogue(Player player, String exp, String nombreTexte) {
        if (!player.hasPermission(xp.permission + ".withdraw")) {
            return text("exp.erreurs.permission");
        }
        Integer count = Nombres.compte(nombreTexte);
        if (count == null || count > xp.maxPerCommand) {
            return remplacer(text("exp.erreurs.nombre"), "%max%", String.valueOf(xp.maxPerCommand));
        }
        boolean bypass = player.hasPermission(BYPASS);
        double tax = bypass ? 0 : xp.taxPercent;
        long total = totalXp(player);
        String raw = exp.trim().toLowerCase(Locale.ROOT);
        long net;
        if (raw.equals(text("exp.mot-tout").toLowerCase(Locale.ROOT)) || raw.equals("all")) {
            if (!player.hasPermission(xp.permission + ".withdraw.all")) {
                return text("exp.erreurs.tout-interdit");
            }
            net = Experience.netMaximum(total, count, tax);
            if (!bypass && net > xp.max) {
                long needed = (long) Math.ceil(total / (double) Experience.cout((long) xp.max, tax));
                return remplacer(text("exp.erreurs.tout-trop"), "%max%", Nombres.entier((long) xp.max),
                    "%nombre%", Nombres.entier(Math.min(needed, xp.maxPerCommand)));
            }
        } else {
            Integer levels = Nombres.niveaux(raw);
            if (levels != null) {
                if (levels > player.getLevel()) {
                    return remplacer(text("exp.erreurs.niveaux"), "%niveau%", Nombres.entier(player.getLevel()));
                }
                long points = Experience.pointsDuNiveau(player.getLevel()) - Experience.pointsDuNiveau(player.getLevel() - levels);
                net = Experience.netMaximum(points, count, tax);
            } else {
                Long points = Nombres.points(raw, Integer.MAX_VALUE);
                if (points == null) {
                    return text("exp.erreurs.exp");
                }
                net = points;
            }
        }
        return creerBouteilles(player, net, count, bypass);
    }

    /** Bouteilles contenant exactement « net » EXP chacune, frais pris en plus. null si c'est fait, sinon l'erreur. */
    private String creerBouteilles(Player player, long net, int count, boolean bypass) {
        double tax = bypass ? 0 : xp.taxPercent;
        if (net <= 0 || (!bypass && net < xp.min)) {
            return remplacer(text("exp.erreurs.min"), "%min%", Nombres.entier((long) xp.min));
        }
        if (!bypass && net > xp.max) {
            return remplacer(text("exp.erreurs.max"), "%max%", Nombres.entier((long) xp.max));
        }
        long fee = Experience.frais(net, tax);
        long cost = (net + fee) * count;
        long total = totalXp(player);
        if (cost > total) {
            return remplacer(text("exp.erreurs.pas-assez"), "%cout%", Nombres.entier(cost), "%exp%", Nombres.entier(total));
        }
        if (!dropOnFloor && player.getInventory().firstEmpty() == -1) {
            return text("exp.erreurs.inventaire-plein");
        }
        ItemStack bottles = xp.create(net, count, player.getName());
        setTotalXp(player, (int) (total - cost));
        give(player, bottles);
        log(xp, "creation", "%player%", player.getName(), "%count%", String.valueOf(count),
            "%amount%", xp.format(net), "%total%", xp.format(cost), "%tax%", xp.format(fee * count));
        String frais = fee > 0 ? remplacer(text("exp.frais"), "%tax%", Nombres.entier(fee * count)) : "";
        msg(player, count == 1 ? "exp.cree.une" : "exp.cree.plusieurs", "%count%", Nombres.entier(count),
            "%amount%", Nombres.entier(net), "%cost%", Nombres.entier(cost), "%frais%", frais);
        sound(player, xp.soundCreate, xp.soundCreateVolume, xp.soundCreatePitch);
        return null;
    }

    static int totalXp(Player player) {
        return Experience.total(player.getLevel(), player.getExp());
    }

    static void setTotalXp(Player player, int total) {
        int points = Math.max(0, total);
        player.setExp(0);
        player.setLevel(0);
        player.setTotalExperience(0);
        player.giveExp(points);
        // giveExp additionne en nombres à virgule, niveau par niveau : à 10 millions d'EXP, il se trompe déjà de 20 points
        int level = Experience.niveauAtteint(points);
        player.setLevel(level);
        player.setExp(Experience.barre(points, level));
    }
}

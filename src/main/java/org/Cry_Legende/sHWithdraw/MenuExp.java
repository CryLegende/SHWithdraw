package org.Cry_Legende.sHWithdraw;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.Cry_Legende.socle.NomsJeu;
import org.Cry_Legende.socle.Voile;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Le menu de /exp, entièrement décrit dans menus.yml : l'EXP du joueur, la mise en bouteille (dialogue), les bouteilles
 * à boire d'un coup, et des boutons vers ce qui se fait avec l'EXP.
 */
final class MenuExp implements Listener {

    static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&').hexCharacter('#').hexColors().build();
    private static final Pattern VALEUR = Pattern.compile("\\{([a-z0-9_-]+)}");
    private static final Pattern CONDITION = Pattern.compile("^\\[(si|sinon):([^\\]]+)]");
    static final String ACCUEIL = "accueil";

    /** Un son : clé Minecraft, volume, hauteur ; clé vide ou « none » = muet. */
    record Son(String cle, float volume, float hauteur) {
        void jouer(Player p) {
            if (cle != null && !cle.isBlank() && !cle.equalsIgnoreCase("none")) {
                p.playSound(p.getLocation(), cle, volume, hauteur);
            }
        }

        static Son lire(ConfigurationSection s, String cle, float volume, float hauteur) {
            if (s == null) {
                return new Son(cle, volume, hauteur);
            }
            return new Son(s.getString("son", cle).trim().toLowerCase(Locale.ROOT), (float) s.getDouble("volume", volume),
                    (float) s.getDouble("hauteur", hauteur));
        }
    }

    /** Un menu ouvert : sa page et l'action de chaque case. */
    private static final class Ecran implements InventoryHolder {
        final String page;
        Inventory inventaire;
        final Map<Integer, List<String>> actions = new HashMap<>();

        Ecran(String page) {
            this.page = page;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventaire;
        }
    }

    /** Valeurs d'un remplissage : {cle} -> texte, conditions [si:cle]. */
    private record Valeurs(Map<String, String> textes, Map<String, Boolean> conditions) {
    }

    private final SHWithdraw plugin;
    private final Map<UUID, Long> derniersClics = new ConcurrentHashMap<>();
    private volatile YamlConfiguration menus;

    MenuExp(SHWithdraw plugin, YamlConfiguration menus) {
        this.plugin = plugin;
        this.menus = menus;
    }

    void recharger(YamlConfiguration nouveaux) {
        this.menus = nouveaux;
    }

    // ------------------------------------------------------------------ ouverture

    /** Ouvre une page, ou la remplit de nouveau si elle est déjà ouverte. */
    void ouvrir(Player p, String page) {
        ConfigurationSection s = menus.getConfigurationSection(page);
        if (s == null) {
            plugin.getLogger().warning("menus.yml : page « " + page + " » absente.");
            return;
        }
        int taille = Math.max(1, Math.min(6, s.getInt("lignes", 5))) * 9;
        Valeurs v = valeurs(p);
        Ecran ecran = null;
        Inventory haut = p.getOpenInventory().getTopInventory();
        if (haut.getHolder(false) instanceof Ecran ouvert && ouvert.page.equals(page) && haut.getSize() == taille) {
            ecran = ouvert;
        }
        boolean nouveau = ecran == null;
        if (nouveau) {
            ecran = new Ecran(page);
            ecran.inventaire = Bukkit.createInventory(ecran, taille, objet(remplir(p, s.getString("titre", ""), v)));
        }
        remplir(p, ecran, s, v);
        if (nouveau) {
            Voile.montrer(p);
            p.openInventory(ecran.inventaire);
        }
    }

    private void remplir(Player p, Ecran ecran, ConfigurationSection s, Valeurs v) {
        Inventory inv = ecran.inventaire;
        inv.clear();
        ecran.actions.clear();
        Material vitre = NomsJeu.materiau(menus.getString("bordure", "BLACK_STAINED_GLASS_PANE"), plugin.getLogger(), "menus.yml bordure");
        if (vitre != null && vitre.isItem() && vitre != Material.AIR) {
            ItemStack pane = new ItemStack(vitre);
            ItemMeta m = pane.getItemMeta();
            m.setHideTooltip(true);
            pane.setItemMeta(m);
            int lignes = inv.getSize() / 9;
            if (s.getBoolean("bordure", true)) {
                for (int k = 0; k < inv.getSize(); k++) {
                    int r = k / 9;
                    int c = k % 9;
                    if (r == 0 || r == lignes - 1 || c == 0 || c == 8) {
                        inv.setItem(k, pane);
                    }
                }
            }
        }
        ConfigurationSection objets = s.getConfigurationSection("objets");
        if (objets != null) {
            for (String id : objets.getKeys(false)) {
                ConfigurationSection o = objets.getConfigurationSection(id);
                if (o == null) {
                    continue;
                }
                String permission = o.getString("permission", "");
                if (!permission.isBlank() && !p.hasPermission(permission.trim())) {
                    continue;
                }
                poser(p, ecran, o, v, o.getStringList("clic"));
            }
        }
        if (!ACCUEIL.equals(ecran.page)) {
            poser(p, ecran, menus.getConfigurationSection("retour"), v, List.of("[accueil]"));
        }
    }

    // ------------------------------------------------------------------ valeurs

    /** L'EXP du joueur, ses bouteilles, les réglages des bouteilles. */
    private Valeurs valeurs(Player p) {
        Map<String, String> t = new HashMap<>();
        Map<String, Boolean> c = new HashMap<>();
        int niveau = p.getLevel();
        long total = SHWithdraw.totalXp(p);
        long dansNiveau = Math.max(0, total - Experience.pointsDuNiveau(niveau));
        long manque = Math.max(0, Experience.pointsPourSuivant(niveau) - dansNiveau);
        double taxe = plugin.taxeBouteille(p);
        long reference = plugin.referenceBouteille();
        long coutReference = Experience.cout(reference, taxe);
        long[] bouteilles = plugin.bouteillesPortees(p);
        t.put("joueur", p.getName());
        t.put("niveau", Nombres.entier(niveau));
        t.put("niveau-suivant", Nombres.entier(niveau + 1L));
        t.put("exp", Nombres.entier(total));
        t.put("manque", Nombres.entier(manque));
        t.put("bouteilles", Nombres.entier(bouteilles[0]));
        t.put("bouteilles-exp", Nombres.entier(bouteilles[1]));
        t.put("taxe", Nombres.montant(taxe));
        t.put("reference", Nombres.entier(reference));
        t.put("cout-reference", Nombres.entier(coutReference));
        long possibles = coutReference <= 0 ? 0 : total / coutReference;
        t.put("possibles", Nombres.entier(possibles));
        t.put("min", Nombres.entier((long) plugin.minBouteille()));
        t.put("max", Nombres.entier((long) plugin.maxBouteille()));
        c.put("exp", total > 0);
        c.put("niveau", niveau > 0);
        c.put("bouteilles", bouteilles[0] > 0);
        c.put("une-bouteille", bouteilles[0] == 1);
        c.put("plusieurs-bouteilles", bouteilles[0] > 1);
        c.put("possibles", possibles > 0);
        c.put("une-possible", possibles == 1);
        c.put("plusieurs-possibles", possibles > 1);
        c.put("taxe", taxe > 0);
        c.put("tout", p.hasPermission("shwithdraw.xpbottle.withdraw.all"));
        return new Valeurs(t, c);
    }

    // ------------------------------------------------------------------ objets

    private void poser(Player p, Ecran ecran, ConfigurationSection o, Valeurs v, List<String> actions) {
        if (o == null) {
            return;
        }
        int place = o.getInt("case", -1);
        if (place < 0 || place >= ecran.inventaire.getSize()) {
            return;
        }
        ecran.inventaire.setItem(place, objet(p, o, v));
        if (!actions.isEmpty()) {
            ecran.actions.put(place, actions);
        } else {
            ecran.actions.remove(place);
        }
    }

    private ItemStack objet(Player p, ConfigurationSection o, Valeurs v) {
        String icone = o.getString("icone", "PAPER");
        ItemStack it;
        if ("TETE_JOUEUR".equalsIgnoreCase(icone)) {
            it = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta sm = (SkullMeta) it.getItemMeta();
            sm.setPlayerProfile(p.getPlayerProfile());
            it.setItemMeta(sm);
        } else {
            Material m = NomsJeu.materiau(icone, plugin.getLogger(), "menus.yml " + o.getCurrentPath() + ".icone");
            it = new ItemStack(m != null && m.isItem() && m != Material.AIR ? m : Material.PAPER);
        }
        ItemMeta m = it.getItemMeta();
        m.displayName(objet(remplir(p, o.getString("nom", ""), v)));
        List<Component> lore = new ArrayList<>();
        for (String l : lignes(p, o.getStringList("lore"), v)) {
            lore.add(objet(l));
        }
        m.lore(lore);
        m.addItemFlags(ItemFlag.values());
        // rien à faire de cet objet tant que cette condition n'est pas remplie : il se voile, sans briller
        String utile = o.getString("voile-sans", "");
        boolean voile = !utile.isBlank() && !condition(p, utile.trim(), v);
        if (voile || o.contains("brillant")) {
            m.setEnchantmentGlintOverride(!voile && o.getBoolean("brillant"));
        }
        it.setItemMeta(m);
        return voile ? Voile.poser(p, it, null) : it;
    }

    /** Un texte d'objet : couleurs, jamais en italique. */
    static Component objet(String texte) {
        return LEGACY.deserialize(texte).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /** Les lignes d'une description, sans celles dont la condition [si:x] / [sinon:x] n'est pas remplie. */
    private List<String> lignes(Player p, List<String> brutes, Valeurs v) {
        List<String> out = new ArrayList<>(brutes.size());
        for (String l : brutes) {
            String ligne = l;
            Matcher m = CONDITION.matcher(ligne);
            if (m.find()) {
                boolean vrai = condition(p, m.group(2), v);
                if ("si".equals(m.group(1)) != vrai) {
                    continue;
                }
                ligne = ligne.substring(m.end());
            }
            out.add(remplir(p, ligne, v));
        }
        return out;
    }

    private boolean condition(Player p, String nom, Valeurs v) {
        if (nom.startsWith("%")) {
            if (!plugin.papi()) {
                return false;
            }
            String r = LienPapi.remplir(p, nom).trim();
            if (r.equalsIgnoreCase("yes") || r.equalsIgnoreCase("oui") || r.equalsIgnoreCase("true")) {
                return true;
            }
            return r.matches(".*[1-9].*") && !r.contains("%");
        }
        if (nom.startsWith("permission:")) {
            return p.hasPermission(nom.substring("permission:".length()).trim());
        }
        return v.conditions().getOrDefault(nom.toLowerCase(Locale.ROOT), false);
    }

    private String remplir(Player p, String texte, Valeurs v) {
        if (texte == null || texte.isEmpty()) {
            return "";
        }
        String t = texte;
        if (t.indexOf('{') >= 0) {
            Matcher m = VALEUR.matcher(t);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                String r = v.textes().get(m.group(1));
                m.appendReplacement(sb, Matcher.quoteReplacement(r == null ? m.group() : r));
            }
            m.appendTail(sb);
            t = sb.toString();
        }
        if (t.indexOf('%') >= 0 && plugin.papi()) {
            t = LienPapi.remplir(p, t);
        }
        return t;
    }

    // ------------------------------------------------------------------ clics

    @EventHandler(priority = EventPriority.LOW)
    public void clic(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Ecran ecran)) {
            return;
        }
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getView().getTopInventory()) {
            return;
        }
        List<String> actions = ecran.actions.get(e.getRawSlot());
        if (actions == null || actions.isEmpty()) {
            return;
        }
        long maintenant = System.currentTimeMillis();
        Long avant = derniersClics.put(p.getUniqueId(), maintenant);
        if (avant != null && maintenant - avant < 250) {
            return;
        }
        for (String a : actions) {
            agir(p, ecran, a.trim());
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void glisser(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Ecran) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void depart(PlayerQuitEvent e) {
        derniersClics.remove(e.getPlayer().getUniqueId());
    }

    private void agir(Player p, Ecran ecran, String action) {
        String a = action.toLowerCase(Locale.ROOT);
        if (a.startsWith("[joueur]")) {
            String cmd = action.substring("[joueur]".length()).trim();
            p.closeInventory();
            plugin.sonClic().jouer(p);
            p.performCommand(cmd.replace("{joueur}", p.getName()));
        } else if (a.startsWith("[console]")) {
            String cmd = action.substring("[console]".length()).trim();
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("{joueur}", p.getName()));
        } else if (a.startsWith("[page]")) {
            plugin.sonClic().jouer(p);
            ouvrir(p, action.substring("[page]".length()).trim());
        } else if (a.equals("[accueil]")) {
            plugin.sonClic().jouer(p);
            ouvrir(p, ACCUEIL);
        } else if (a.equals("[bouteille]")) {
            plugin.sonClic().jouer(p);
            ouvrirBouteille(p, null, null, null);
        } else if (a.equals("[boire]")) {
            plugin.boireTout(p);
            ouvrir(p, ecran.page);
        } else if (a.equals("[fermer]")) {
            p.closeInventory();
        }
    }

    // ------------------------------------------------------------------ mise en bouteille

    /** Dialogue « Mettre en bouteille » ; erreur et valeurs déjà écrites quand il revient après une saisie refusée. */
    void ouvrirBouteille(Player p, String erreur, String exp, String nombre) {
        if (!plugin.dialogues().possible(p)) {
            p.closeInventory();
            String texte = plugin.texte("exp.sans-dialogue");
            if (!texte.isEmpty()) {
                p.sendMessage(LEGACY.deserialize(texte).clickEvent(ClickEvent.suggestCommand("/xpbottle ")));
            }
            return;
        }
        p.closeInventory();
        long total = SHWithdraw.totalXp(p);
        double taxe = plugin.taxeBouteille(p);
        long reference = plugin.referenceBouteille();
        String[] remplacements = {
                "%exp%", Nombres.entier(total),
                "%taxe%", Nombres.montant(taxe),
                "%reference%", Nombres.entier(reference),
                "%cout-reference%", Nombres.entier(Experience.cout(reference, taxe)),
                "%min%", Nombres.entier((long) plugin.minBouteille()),
                "%max%", Nombres.entier((long) plugin.maxBouteille())};
        List<String> lignes = new ArrayList<>();
        for (String l : plugin.lignes(taxe > 0 ? "exp.dialogue.lignes" : "exp.dialogue.lignes-sans-frais")) {
            lignes.add(SHWithdraw.remplacer(l, remplacements));
        }
        if (p.hasPermission("shwithdraw.xpbottle.withdraw.all")) {
            String tout = plugin.texte("exp.dialogue.ligne-tout");
            if (!tout.isEmpty()) {
                lignes.add(SHWithdraw.remplacer(tout, remplacements));
            }
        }
        String initialExp = exp;
        if (initialExp == null) {
            long net = total >= Experience.cout(reference, taxe) ? reference : Experience.netMaximum(total, 1, taxe);
            initialExp = net >= plugin.minBouteille() ? Nombres.entier(net) : Nombres.entier(reference);
        }
        Dialogues.Ecran ecran = new Dialogues.Ecran(lignes, erreur,
                List.of(new Dialogues.Champ("exp", plugin.texte("exp.dialogue.champ-exp"), initialExp, 24),
                        new Dialogues.Champ("nombre", plugin.texte("exp.dialogue.champ-nombre"), nombre == null ? "1" : nombre, 4)),
                plugin.texte("exp.dialogue.valider"), plugin.texte("exp.dialogue.annuler"));
        plugin.dialogues().montrer(p, "bouteille", ecran, (q, valide, v) -> {
            if (!valide) {
                plugin.dialogues().fermer(q);
                return;
            }
            String texteExp = v.getOrDefault("exp", "").trim();
            String texteNombre = v.getOrDefault("nombre", "").trim();
            String refus = plugin.bouteillesDepuisDialogue(q, texteExp, texteNombre.isEmpty() ? "1" : texteNombre);
            if (refus != null) {
                plugin.sonErreur().jouer(q);
                ouvrirBouteille(q, refus, texteExp, texteNombre);
                return;
            }
            plugin.dialogues().fermer(q);
        });
    }

    /** Ferme les menus encore ouverts (arrêt du plugin). */
    void fermerTout() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Ecran) {
                p.closeInventory();
            }
        }
    }
}

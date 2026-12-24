package org.Cry_Legende.sHWithdraw;

import de.tr7zw.nbtapi.NBT;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.Cry_Legende.socle.NomsJeu;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Un type d'objet encaissable (chèque ou bouteille d'EXP). Ses clés NBT sont fixes : les objets déjà en jeu restent encaissables.
 */
final class NoteType {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    final String id;
    final String permission;
    // Début de la ligne de signataire des objets d'un ancien format ("Fait par:", "Enchanteur:")
    private final String ancienLibelle;
    // Matière quand celle de la config n'existe pas : celle des objets déjà en jeu
    private final Material materiauUsuel;

    Material material;
    boolean glow;
    String nbtKey;
    String playerName;
    String serverName;
    List<String> playerLore;
    List<String> serverLore;
    double min;
    double max;
    int maxPerCommand;
    double taxPercent;
    String soundCreate;
    float soundCreateVolume;
    float soundCreatePitch;
    String soundRedeem;
    float soundRedeemVolume;
    float soundRedeemPitch;
    boolean autoCollect;
    private DecimalFormat format;
    // Lignes du lore-joueur qui portent le signataire, en texte avec couleurs puis en texte brut
    private List<Pattern> signataireCouleurs = List.of();
    private List<Pattern> signataireBrut = List.of();

    NoteType(String id, String permission, String ancienLibelle, Material materiauUsuel) {
        this.id = id;
        this.permission = permission;
        this.ancienLibelle = ancienLibelle;
        this.materiauUsuel = materiauUsuel;
    }

    void load(ConfigurationSection s, Logger log) {
        Material configured = NomsJeu.materiau(s.getString("materiau"), log, "config.yml " + id + ".materiau");
        material = configured == null || !configured.isItem() || configured.isAir() ? materiauUsuel : configured;
        glow = s.getBoolean("brillant", true);
        nbtKey = s.getString("cle-nbt");
        playerName = s.getString("nom-joueur", "");
        serverName = s.getString("nom-serveur", playerName);
        playerLore = s.getStringList("lore-joueur");
        serverLore = s.getStringList("lore-serveur");
        min = s.getDouble("min", 1);
        max = s.getDouble("max", Double.MAX_VALUE);
        maxPerCommand = Math.max(1, s.getInt("max-par-commande", 64));
        taxPercent = Math.max(0, Math.min(100, s.getDouble("taxe", 0)));
        soundCreate = s.getString("son-creation", "");
        soundCreateVolume = (float) s.getDouble("son-creation-volume", 1.0);
        soundCreatePitch = (float) s.getDouble("son-creation-hauteur", 1.0);
        soundRedeem = s.getString("son-encaissement", "");
        soundRedeemVolume = (float) s.getDouble("son-encaissement-volume", 1.0);
        soundRedeemPitch = (float) s.getDouble("son-encaissement-hauteur", 1.0);
        autoCollect = s.getBoolean("ramassage-auto", true);
        format = ecriture(s.getString("format", "###,##0.00"), log);
        List<Pattern> couleurs = new ArrayList<>();
        List<Pattern> brut = new ArrayList<>();
        for (String line : playerLore) {
            if (line.contains("%player%")) {
                String colore = color(line);
                couleurs.add(motifSignataire(colore, true));
                brut.add(motifSignataire(ChatColor.stripColor(colore), false));
            }
        }
        signataireCouleurs = couleurs;
        signataireBrut = brut;
    }

    /** Écriture des montants d'après « format » ; un motif illisible est dit et laisse la place à deux décimales. */
    private DecimalFormat ecriture(String motif, Logger log) {
        DecimalFormatSymbols symboles = DecimalFormatSymbols.getInstance(Locale.ENGLISH);
        DecimalFormat f;
        try {
            f = new DecimalFormat(motif, symboles);
        } catch (IllegalArgumentException e) {
            log.warning("config.yml " + id + ".format : « " + motif + " » n'est pas un format de nombre, ###,##0.00 est pris.");
            f = new DecimalFormat("###,##0.00", symboles);
        }
        f.setRoundingMode(RoundingMode.DOWN);
        return f;
    }

    // DecimalFormat n'est pas fait pour deux fils à la fois : la conversion des objets peut tourner pendant une commande
    synchronized String format(double value) {
        return format.format(value);
    }

    /**
     * signer null : objet "serveur" (donné par une commande), sans signataire dans le lore.
     */
    ItemStack create(double value, int count, String signer) {
        ItemStack item = new ItemStack(material, Math.max(1, count));
        ItemMeta meta = item.getItemMeta();
        boolean signed = signer != null;
        meta.setDisplayName(color(signed ? playerName : serverName));
        List<String> lore = new ArrayList<>();
        for (String line : signed ? playerLore : serverLore) {
            lore.add(color(line.replace("%amount%", format(value)).replace("%player%", signed ? signer : "")));
        }
        meta.setLore(lore);
        if (glow) {
            meta.setEnchantmentGlintOverride(true);
        }
        item.setItemMeta(meta);
        // Clés NBT fixes : elles identifient l'objet et sa valeur
        NBT.modify(item, nbt -> {
            nbt.setDouble(nbtKey, value);
            nbt.setBoolean("bCraft", true);
        });
        return item;
    }

    /**
     * Valeur enregistrée dans l'objet, ou -1 si ce n'est pas un objet de ce type.
     */
    double read(ItemStack item) {
        if (item == null || item.getType() != material || !item.hasItemMeta()) {
            return -1;
        }
        return NBT.get(item, nbt -> nbt.hasTag(nbtKey) ? nbt.getDouble(nbtKey) : -1d);
    }

    /**
     * Signataires possibles d'un objet de ce type d'après son lore, du plus fidèle au plus simple (avec les couleurs
     * saisies, puis en texte brut) ; vide si l'objet n'est pas signé. Reconnaît la ligne du lore-joueur actuel et celle
     * des objets d'un ancien format.
     */
    List<String> signataires(ItemStack item) {
        Set<String> trouves = new LinkedHashSet<>();
        ItemMeta meta = item.getItemMeta();
        List<Component> lore = meta == null ? null : meta.lore();
        if (lore == null) {
            return List.of();
        }
        for (Component line : lore) {
            String colore = LEGACY.serialize(line);
            String brut = PLAIN.serialize(line);
            for (Pattern motif : signataireCouleurs) {
                ajouter(trouves, motif, colore);
            }
            for (Pattern motif : signataireBrut) {
                ajouter(trouves, motif, brut);
            }
            if (brut.startsWith(ancienLibelle)) {
                String nom = brut.substring(ancienLibelle.length()).trim();
                if (!nom.isEmpty()) {
                    trouves.add(nom);
                }
            }
        }
        return new ArrayList<>(trouves);
    }

    private static void ajouter(Set<String> trouves, Pattern motif, String ligne) {
        Matcher m = motif.matcher(ligne);
        if (m.matches() && !m.group(1).isBlank()) {
            trouves.add(m.group(1));
        }
    }

    /**
     * Ligne de lore-joueur où %player% devient le signataire cherché et %amount% n'importe quel montant. Avec couleurs, la
     * couleur placée juste avant %player% est facultative : un signataire qui a la sienne la remplace dans le texte lu.
     */
    private static Pattern motifSignataire(String modele, boolean couleurs) {
        int i = modele.indexOf("%player%");
        String avant = modele.substring(0, i);
        String couleur = "";
        if (couleurs) {
            Matcher fin = Pattern.compile("(?:§[0-9a-fk-or])+$").matcher(avant);
            if (fin.find()) {
                couleur = fin.group();
                avant = avant.substring(0, fin.start());
            }
        }
        return Pattern.compile(morceau(avant) + "(?:" + Pattern.quote(couleur) + ")?(.+?)" + morceau(modele.substring(i + "%player%".length())), Pattern.DOTALL);
    }

    private static String morceau(String texte) {
        List<String> parties = new ArrayList<>();
        for (String partie : texte.split("%amount%", -1)) {
            parties.add(Pattern.quote(partie));
        }
        return String.join(".*?", parties);
    }

    static String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }
}

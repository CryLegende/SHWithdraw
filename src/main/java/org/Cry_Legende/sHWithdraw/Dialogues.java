package org.Cry_Legende.sHWithdraw;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.Cry_Legende.socle.DialogBlindness;
import org.Cry_Legende.socle.ViaSupport;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Saisies par dialogue natif (clients 1.21.6 et plus ; Geyser les montre en formulaire) : des champs de texte avec Valider
 * et Annuler. Chaque dialogue affiché reçoit un jeton aléatoire glissé dans la clé de ses boutons
 * (<code>shwithdraw:&lt;saisie&gt;/&lt;jeton&gt;/&lt;action&gt;</code>) et un seul dialogue est attendu par joueur : un clic
 * n'est pris qu'une fois, avant l'expiration, s'il correspond. L'action revérifie ensuite tout (EXP, permissions).
 */
final class Dialogues implements Listener {

    static final String NAMESPACE = "shwithdraw";
    private static final String VALIDER = "valider";
    private static final String ANNULER = "annuler";
    /** Bouton d'un choix tout fait : « choix0 », « choix1 »... Son numéro est rendu dans la valeur du même nom. */
    static final String CHOIX = "choix";
    private static final int LARGEUR = 300;
    private static final int LARGEUR_BOUTON = 200;
    private static final SecureRandom HASARD = new SecureRandom();

    /** Réponse du joueur, sur le fil principal ; valeurs vides si Annuler. */
    interface Reponse {
        void accepter(Player joueur, boolean valide, Map<String, String> valeurs);
    }

    record Champ(String id, String libelle, String initial, int max) {
    }

    /** Un choix tout fait, proposé par son propre bouton sous « Valider ». */
    record Choix(String libelle, String infobulle) {
    }

    /** Contenu : lignes (la première est le titre), erreur en tête (null : aucune), champs, boutons, choix tout faits. */
    record Ecran(List<String> lignes, String erreur, List<Champ> champs, String oui, String non, List<Choix> choix) {
        Ecran(List<String> lignes, String erreur, List<Champ> champs, String oui, String non) {
            this(lignes, erreur, champs, oui, non, List.of());
        }
    }

    private record Attente(String saisie, String jeton, long expire, List<String> champs, int choix, Reponse reponse) {
        /** Numéro du choix de cette action, -1 si ce n'en est pas un de ce dialogue. */
        int choix(String action) {
            if (action.length() != CHOIX.length() + 1 || !action.startsWith(CHOIX)) {
                return -1;
            }
            int n = action.charAt(CHOIX.length()) - '0';
            return n >= 0 && n < choix ? n : -1;
        }
    }

    private final SHWithdraw plugin;
    private final DialogBlindness aveuglement;
    private final Map<UUID, Attente> attentes = new ConcurrentHashMap<>();

    Dialogues(SHWithdraw plugin, DialogBlindness aveuglement) {
        this.plugin = plugin;
        this.aveuglement = aveuglement;
    }

    /** Dialogues activés et client assez récent (sans ViaVersion, tous les clients ont la version du serveur). */
    boolean possible(Player p) {
        if (!plugin.dialoguesActifs()) {
            return false;
        }
        try {
            return !plugin.getServer().getPluginManager().isPluginEnabled("ViaVersion") || ViaSupport.protocol(p) >= plugin.protocoleMin();
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** Affiche le dialogue au tick suivant (le temps qu'un menu ouvert se ferme). Faux s'il n'a pas pu être préparé. */
    boolean montrer(Player p, String saisie, Ecran ecran, Reponse reponse) {
        byte[] octets = new byte[16];
        HASARD.nextBytes(octets);
        List<String> champs = new ArrayList<>();
        for (Champ c : ecran.champs()) {
            champs.add(c.id());
        }
        Attente a = new Attente(saisie, HexFormat.of().formatHex(octets), System.nanoTime() + 600_000_000_000L, champs,
                Math.min(10, ecran.choix().size()), reponse);
        Dialog d;
        try {
            d = construire(a, ecran);
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING, "Dialogue « " + saisie + " » impossible pour " + p.getName() + " : " + e, e);
            return false;
        }
        attentes.put(p.getUniqueId(), a);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (attentes.get(p.getUniqueId()) != a || !p.isOnline()) {
                return;
            }
            try {
                aveuglement.show(p, d);
            } catch (RuntimeException e) {
                attentes.remove(p.getUniqueId(), a);
                plugin.getLogger().log(Level.WARNING, "Affichage du dialogue « " + saisie + " » impossible pour " + p.getName() + " : " + e, e);
            }
        });
        return true;
    }

    private static Dialog construire(Attente a, Ecran e) {
        List<DialogBody> corps = new ArrayList<>();
        for (int i = 0; i < e.lignes().size(); i++) {
            corps.add(DialogBody.plainMessage(MenuExp.LEGACY.deserialize(e.lignes().get(i)), LARGEUR));
            if (i == 1 && e.erreur() != null && !e.erreur().isEmpty()) {
                corps.add(DialogBody.plainMessage(MenuExp.LEGACY.deserialize(e.erreur()), LARGEUR));
            }
        }
        if (e.lignes().size() < 2 && e.erreur() != null && !e.erreur().isEmpty()) {
            corps.add(DialogBody.plainMessage(MenuExp.LEGACY.deserialize(e.erreur()), LARGEUR));
        }
        List<DialogInput> champs = new ArrayList<>();
        for (Champ c : e.champs()) {
            int max = Math.max(1, c.max());
            TextDialogInput.Builder b = DialogInput.text(c.id(), MenuExp.LEGACY.deserialize(c.libelle())).width(LARGEUR).maxLength(max);
            if (c.initial() != null && !c.initial().isEmpty()) {
                // le client refuse (et déconnecte) un texte initial plus long que la limite
                b.initial(c.initial().length() > max ? c.initial().substring(0, max) : c.initial());
            }
            champs.add(b.build());
        }
        // titre vide : l'icône d'avertissement du client reste seule sur sa ligne, le titre est la première ligne du corps
        DialogBase base = DialogBlindness.stayOpen(DialogBase.builder(Component.empty()))
                .canCloseWithEscape(true)
                .body(corps)
                .inputs(champs)
                .build();
        ActionButton non = ActionButton.builder(MenuExp.LEGACY.deserialize(e.non()))
                .action(DialogAction.customClick(cle(a.saisie(), a.jeton(), ANNULER), null)).build();
        if (a.choix() == 0) {
            ActionButton oui = ActionButton.builder(MenuExp.LEGACY.deserialize(e.oui()))
                    .action(DialogAction.customClick(cle(a.saisie(), a.jeton(), VALIDER), null)).build();
            return Dialog.create(f -> f.empty().base(base).type(DialogType.confirmation(oui, non)));
        }
        // le bouton principal d'abord, un choix par ligne, Annuler tout en bas (Échap fait pareil)
        List<ActionButton> boutons = new ArrayList<>();
        boutons.add(ActionButton.builder(MenuExp.LEGACY.deserialize(e.oui())).width(LARGEUR_BOUTON)
                .action(DialogAction.customClick(cle(a.saisie(), a.jeton(), VALIDER), null)).build());
        for (int i = 0; i < a.choix(); i++) {
            Choix c = e.choix().get(i);
            boutons.add(ActionButton.builder(MenuExp.LEGACY.deserialize(c.libelle())).width(LARGEUR_BOUTON)
                    .tooltip(MenuExp.LEGACY.deserialize(c.infobulle()))
                    .action(DialogAction.customClick(cle(a.saisie(), a.jeton(), CHOIX + i), null)).build());
        }
        return Dialog.create(f -> f.empty().base(base).type(DialogType.multiAction(boutons, non, 1)));
    }

    private static Key cle(String saisie, String jeton, String action) {
        return Key.key(NAMESPACE, saisie + "/" + jeton + "/" + action);
    }

    @EventHandler
    public void depart(PlayerQuitEvent e) {
        attentes.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void clic(PlayerCustomClickEvent e) {
        Key id = e.getIdentifier();
        if (!NAMESPACE.equals(id.namespace()) || !(e.getCommonConnection() instanceof PlayerGameConnection jeu)) {
            return;
        }
        Player p = jeu.getPlayer();
        String[] parts = id.value().split("/", -1);
        if (parts.length != 3 || parts[1].length() != 32) {
            return;
        }
        Attente a = attentes.get(p.getUniqueId());
        int choix = a == null ? -1 : a.choix(parts[2]);
        if (a == null || !a.saisie().equals(parts[0]) || !(VALIDER.equals(parts[2]) || ANNULER.equals(parts[2]) || choix >= 0)
                || !MessageDigest.isEqual(a.jeton().getBytes(StandardCharsets.UTF_8), parts[1].getBytes(StandardCharsets.UTF_8))
                || !attentes.remove(p.getUniqueId(), a)) {
            return;
        }
        boolean valide = VALIDER.equals(parts[2]) || choix >= 0;
        Map<String, String> valeurs = new HashMap<>();
        if (choix >= 0) {
            valeurs.put(CHOIX, String.valueOf(choix));
        }
        if (valide) {
            try {
                DialogResponseView v = e.getDialogResponseView();
                for (String c : a.champs()) {
                    String t = v == null ? null : v.getText(c);
                    valeurs.put(c, t == null ? "" : t);
                }
            } catch (RuntimeException ignored) {
                // réponse illisible : champs vides
            }
        }
        boolean expire = System.nanoTime() - a.expire() >= 0;
        Runnable suite = () -> {
            if (!p.isOnline()) {
                return;
            }
            if (expire) {
                aveuglement.close(p);
                plugin.message(p, "exp.expire");
                return;
            }
            try {
                a.reponse().accepter(p, valide, valeurs);
            } catch (RuntimeException ex) {
                plugin.getLogger().log(Level.WARNING, "Dialogue « " + parts[0] + " » de " + p.getName() + " : " + ex, ex);
            }
        };
        if (plugin.getServer().isPrimaryThread()) {
            suite.run();
        } else {
            plugin.getServer().getScheduler().runTask(plugin, suite);
        }
    }

    /** Ferme le dialogue affiché (s'il y en a un) et rend la vue. */
    void fermer(Player p) {
        aveuglement.close(p);
    }

    void vider() {
        attentes.clear();
    }
}

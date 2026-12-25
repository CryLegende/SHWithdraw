package org.Cry_Legende.sHWithdraw;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * /exp et /xp. Seules, le menu de l'EXP du joueur ; « /exp bouteille » le dialogue de mise en bouteille. Tout le reste
 * (give, set, take, show, reset…) part à la commande /exp d'EssentialsX, inchangée. Après un « give », chaque joueur qui a
 * reçu de l'EXP voit la ligne de gain « +X EXP (/exp) » (EssentialsX ne prévient que celui qui a lancé la commande) : les
 * récompenses qui donnent de l'EXP par « exp give » n'écrivent donc pas leur propre ligne.
 */
final class CommandeExp implements CommandExecutor, TabCompleter {

    private static final Set<String> BOUTEILLE = Set.of("bouteille", "bouteilles", "bottle", "xpbottle");
    private static final List<String> SOUS = List.of("give", "set", "take", "show", "reset");

    private final SHWithdraw plugin;

    CommandeExp(SHWithdraw plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, String @NotNull [] args) {
        if (sender instanceof Player p && p.hasPermission("shwithdraw.menu")) {
            if (args.length == 0) {
                plugin.menu().ouvrir(p, MenuExp.ACCUEIL);
                return true;
            }
            if (args.length == 1 && BOUTEILLE.contains(args[0].toLowerCase(Locale.ROOT))) {
                plugin.menu().ouvrirBouteille(p, null, null, null);
                return true;
            }
        }
        // EssentialsX répondrait par sa page d'aide, codes de mise en forme compris
        if (args.length > 0 && !SOUS.contains(args[0].toLowerCase(Locale.ROOT))) {
            plugin.message(sender, sender.hasPermission("essentials.exp.give") ? "exp.usage" : "exp.usage-joueur");
            return true;
        }
        transmettre(sender, args);
        return true;
    }

    /** La commande d'EssentialsX, puis la ligne de gain pour chaque joueur visé dont l'EXP a monté. */
    private void transmettre(CommandSender sender, String[] args) {
        boolean don = args.length >= 3 && args[0].equalsIgnoreCase("give");
        Map<Player, Long> avant = new LinkedHashMap<>();
        if (don) {
            for (Player cible : cibles(args[1])) {
                avant.put(cible, (long) SHWithdraw.totalXp(cible));
            }
        }
        PluginCommand essentials = Bukkit.getPluginCommand("essentials:exp");
        if (essentials != null && essentials.getPlugin() != plugin && essentials.getPlugin().isEnabled()) {
            // Appel direct, pas dispatchCommand : une commande lancée pendant une commande est mise en file et passerait
            // après la mesure. Le libellé « essentials:exp » empêche EssentialsX de la renvoyer vers celle de ce plugin.
            essentials.execute(sender, "essentials:exp", args);
        } else if (don) {
            donnerSansEssentials(sender, args, avant.keySet());
        } else {
            plugin.message(sender, "exp.usage");
            return;
        }
        for (Map.Entry<Player, Long> e : avant.entrySet()) {
            Player cible = e.getKey();
            if (!cible.isOnline()) {
                continue;
            }
            long gain = SHWithdraw.totalXp(cible) - e.getValue();
            if (gain > 0) {
                plugin.message(cible, "exp.gain", "%amount%", Nombres.entier(gain));
            }
        }
    }

    /** Joueurs visés comme le fait EssentialsX : pseudo exact, sinon début de pseudo ; « * » et « ** » : tous. */
    private static List<Player> cibles(String nom) {
        List<Player> out = new ArrayList<>();
        if (nom.equals("*") || nom.equals("**")) {
            out.addAll(Bukkit.getOnlinePlayers());
            return out;
        }
        Player exact = Bukkit.getPlayerExact(nom);
        if (exact != null) {
            out.add(exact);
            return out;
        }
        out.addAll(Bukkit.matchPlayer(nom));
        return out;
    }

    /** Sans EssentialsX : « give &lt;joueur&gt; &lt;points&gt; » ou « &lt;niveaux&gt;L ». */
    private void donnerSansEssentials(CommandSender sender, String[] args, Iterable<Player> cibles) {
        if (!sender.hasPermission("essentials.exp.give")) {
            plugin.message(sender, "pas-de-permission");
            return;
        }
        String brut = args[2].toLowerCase(Locale.ROOT);
        boolean niveaux = brut.endsWith("l");
        Long n = Nombres.points(niveaux ? brut.substring(0, brut.length() - 1) : brut, Integer.MAX_VALUE);
        if (n == null) {
            plugin.message(sender, "pas-un-nombre", "%amount%", args[2]);
            return;
        }
        for (Player cible : cibles) {
            if (niveaux) {
                cible.giveExpLevels((int) Math.min(Integer.MAX_VALUE, n));
            } else {
                SHWithdraw.setTotalXp(cible, (int) Math.min(Integer.MAX_VALUE, SHWithdraw.totalXp(cible) + n));
            }
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String alias, String @NotNull [] args) {
        if (args.length == 1) {
            List<String> permises = new ArrayList<>();
            for (String s : SOUS) {
                if (sender.hasPermission("essentials.exp." + s) || (s.equals("show") && sender.hasPermission("essentials.exp.others"))) {
                    permises.add(s);
                }
            }
            if (sender.hasPermission("shwithdraw.menu") && sender.hasPermission("shwithdraw.xpbottle.withdraw")) {
                permises.add("bouteille");
            }
            return StringUtil.copyPartialMatches(args[0], permises, new ArrayList<>());
        }
        if (args.length == 2 && SOUS.contains(args[0].toLowerCase(Locale.ROOT))
                && (sender.hasPermission("essentials.exp.others") || sender.hasPermission("essentials.exp." + args[0].toLowerCase(Locale.ROOT)))) {
            return null;
        }
        return List.of();
    }
}

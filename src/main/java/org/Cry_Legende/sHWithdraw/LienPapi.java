package org.Cry_Legende.sHWithdraw;

import org.Cry_Legende.socle.Variables;
import org.bukkit.entity.Player;

/** Seule classe qui touche à PlaceholderAPI : jamais chargée sans lui. */
final class LienPapi {

    private LienPapi() {
    }

    static String remplir(Player p, String texte) {
        return Variables.remplacer(p, texte);
    }
}

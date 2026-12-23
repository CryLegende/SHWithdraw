package org.Cry_Legende.sHWithdraw;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

/**
 * Les derniers montants de chèque choisis par un joueur, du plus récent au plus ancien, sans doublon. Gardés avec les
 * données du joueur : rien en base, rien à purger.
 */
final class MontantsRecents {

    private final NamespacedKey cle;

    MontantsRecents(NamespacedKey cle) {
        this.cle = cle;
    }

    long[] lire(Player joueur) {
        long[] v = joueur.getPersistentDataContainer().get(cle, PersistentDataType.LONG_ARRAY);
        return v == null ? new long[0] : v;
    }

    /** Note un montant choisi (entier) ; « max » à 0 : rien n'est gardé. */
    void noter(Player joueur, double montant, int max) {
        long entier = (long) montant;
        if (max <= 0 || entier <= 0 || entier != montant) {
            return;
        }
        joueur.getPersistentDataContainer().set(cle, PersistentDataType.LONG_ARRAY, ajouter(lire(joueur), entier, max));
    }

    /** « montant » en tête, les autres derrière dans leur ordre, « max » au plus. */
    static long[] ajouter(long[] avant, long montant, int max) {
        long[] out = new long[Math.max(1, max)];
        int n = 0;
        out[n++] = montant;
        for (int i = 0; i < avant.length && n < out.length; i++) {
            if (avant[i] != montant) {
                out[n++] = avant[i];
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }
}

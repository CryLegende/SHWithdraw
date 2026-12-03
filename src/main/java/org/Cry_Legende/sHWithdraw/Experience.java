package org.Cry_Legende.sHWithdraw;

/**
 * Calculs d'EXP (formules vanilla) et prix d'une bouteille faite depuis le menu : la bouteille contient exactement ce que
 * le joueur demande, les frais sont pris en plus sur son EXP.
 */
final class Experience {

    private Experience() {
    }

    /** EXP totale du niveau 0 jusqu'au début de ce niveau. */
    static long pointsDuNiveau(int niveau) {
        long n = Math.max(0, niveau);
        if (n <= 16) {
            return n * n + 6 * n;
        }
        if (n <= 31) {
            return (long) (2.5 * n * n - 40.5 * n + 360);
        }
        return (long) (4.5 * n * n - 162.5 * n + 2220);
    }

    /** EXP qu'il faut pour passer de ce niveau au suivant. */
    static int pointsPourSuivant(int niveau) {
        if (niveau <= 15) {
            return 2 * niveau + 7;
        }
        if (niveau <= 30) {
            return 5 * niveau - 38;
        }
        return 9 * niveau - 158;
    }

    /** Niveau atteint depuis 0 avec autant d'EXP. */
    static int niveauAtteint(long points) {
        int niveau = 0;
        while (niveau < 1_000_000 && pointsDuNiveau(niveau + 1) <= points) {
            niveau++;
        }
        return niveau;
    }

    /** Frais d'une bouteille de « net » EXP : pourcentage arrondi à l'EXP supérieure. */
    static long frais(long net, double taxe) {
        if (taxe <= 0 || net <= 0) {
            return 0;
        }
        // arrondi au centième avant le plafond : 1000 x 1 % = 10, pas 10,000000000002 -> 11
        double brut = Math.round(net * taxe) / 100.0;
        return (long) Math.ceil(brut - 1e-9);
    }

    /** EXP retirée au joueur pour une bouteille de « net » EXP. */
    static long cout(long net, double taxe) {
        return net + frais(net, taxe);
    }

    /** La plus grande bouteille (EXP contenue) dont « nombre » exemplaires coûtent au plus « disponible ». 0 si aucune. */
    static long netMaximum(long disponible, int nombre, double taxe) {
        if (disponible <= 0 || nombre <= 0) {
            return 0;
        }
        long parBouteille = disponible / nombre;
        long net = (long) Math.floor(parBouteille * 100.0 / (100.0 + Math.max(0, taxe)));
        while (net > 0 && cout(net, taxe) > parBouteille) {
            net--;
        }
        while (cout(net + 1, taxe) <= parBouteille) {
            net++;
        }
        return Math.max(0, net);
    }
}

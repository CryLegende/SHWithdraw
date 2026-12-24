package org.Cry_Legende.sHWithdraw;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalculsTest {

    @Test
    void niveauxVanilla() {
        assertEquals(0, Experience.pointsDuNiveau(0));
        assertEquals(352, Experience.pointsDuNiveau(16));
        assertEquals(1395, Experience.pointsDuNiveau(30));
        assertEquals(30970, Experience.pointsDuNiveau(100));
        assertEquals(26, Experience.niveauAtteint(1000));
        assertEquals(100, Experience.niveauAtteint(30970));
        assertEquals(37, Experience.pointsPourSuivant(15));
        assertEquals(42, Experience.pointsPourSuivant(16));
        assertEquals(112, Experience.pointsPourSuivant(30));
    }

    /** Le calcul du jeu (Player#giveExp depuis le niveau 0) : il additionne en nombres à virgule. */
    private static long commeLeJeu(int points) {
        int niveau = 0;
        float barre = (float) points / Experience.pointsPourSuivant(0);
        while (barre >= 1f) {
            barre = (barre - 1f) * Experience.pointsPourSuivant(niveau);
            niveau++;
            barre /= Experience.pointsPourSuivant(niveau);
        }
        return Experience.total(niveau, barre);
    }

    /** Une bouteille faite ou bue laisse exactement l'EXP attendue, aussi aux très gros totaux où le jeu se trompe. */
    @Test
    void expExacte() {
        assertEquals(10_000, commeLeJeu(10_000));
        long ecart = 0;
        for (int points = 10_000_000; points < 10_050_000; points += 7) {
            ecart = Math.max(ecart, Math.abs(commeLeJeu(points) - points));
        }
        assertTrue(ecart >= 10, "le calcul du jeu suffirait : " + ecart);

        for (long points = 0; points <= Integer.MAX_VALUE; points += points < 100_000 ? 1 : 9_973) {
            relue((int) points);
        }
        for (int niveau = 1; niveau <= 21_863; niveau++) {
            relue((int) Experience.pointsDuNiveau(niveau) - 1);
            relue((int) Experience.pointsDuNiveau(niveau));
        }
        relue(Integer.MAX_VALUE);
    }

    private static void relue(int points) {
        int niveau = Experience.niveauAtteint(points);
        float barre = Experience.barre(points, niveau);
        assertTrue(barre >= 0f && barre < 1f, points + " : barre " + barre);
        assertEquals(points, Experience.total(niveau, barre));
    }

    /** Un niveau donné par le staff au-delà de ce que le jeu sait compter ne rend pas une EXP négative. */
    @Test
    void niveauDemesure() {
        assertEquals(Integer.MAX_VALUE, Experience.total(30_000, 0.5f));
        assertEquals(Integer.MAX_VALUE, Experience.total(Integer.MAX_VALUE, 0.99f));
    }

    @Test
    void fraisEnPlus() {
        // 1 % : une bouteille de 1 000 coûte 1 010, comme les « /xpbottle 1010 » des joueurs, mais contient bien 1 000
        assertEquals(10, Experience.frais(1000, 1));
        assertEquals(1010, Experience.cout(1000, 1));
        assertEquals(1, Experience.frais(25, 1));
        assertEquals(0, Experience.frais(1000, 0));
        assertEquals(5, Experience.frais(100, 5));
        assertEquals(31280, Experience.cout(30970, 1));
    }

    @Test
    void plusGrandeBouteille() {
        assertEquals(1000, Experience.netMaximum(1010, 1, 1));
        assertEquals(999, Experience.netMaximum(1009, 1, 1));
        assertEquals(500, Experience.netMaximum(1010, 2, 1));
        assertEquals(0, Experience.netMaximum(0, 1, 1));
        for (long dispo = 1; dispo < 5000; dispo += 7) {
            for (int n = 1; n <= 3; n++) {
                long net = Experience.netMaximum(dispo, n, 1);
                assertTrue(Experience.cout(net, 1) * n <= dispo || net == 0, dispo + "/" + n);
                assertTrue(Experience.cout(net + 1, 1) * n > dispo, dispo + "/" + n);
            }
        }
    }

    @Test
    void lectureDesMontants() {
        assertEquals(1000L, Nombres.points("1000", Integer.MAX_VALUE));
        assertEquals(1000L, Nombres.points("1 000", Integer.MAX_VALUE));
        assertEquals(1000L, Nombres.points("1.000", Integer.MAX_VALUE));
        assertEquals(1000L, Nombres.points("1k", Integer.MAX_VALUE));
        assertEquals(1500L, Nombres.points("1,5k", Integer.MAX_VALUE));
        assertEquals(2500L, Nombres.points("2.5K", Integer.MAX_VALUE));
        assertEquals(2_000_000L, Nombres.points("2m", Integer.MAX_VALUE));
        assertEquals(12L, Nombres.points("12,7", Integer.MAX_VALUE));
        assertNull(Nombres.points("0", Integer.MAX_VALUE));
        assertNull(Nombres.points("-5", Integer.MAX_VALUE));
        assertNull(Nombres.points("abc", Integer.MAX_VALUE));
        assertNull(Nombres.points("5000m", Integer.MAX_VALUE));
        assertEquals(30, Nombres.niveaux("30 niveaux"));
        assertEquals(30, Nombres.niveaux("30l"));
        assertEquals(5, Nombres.niveaux("5 lvl"));
        assertNull(Nombres.niveaux("30"));
        assertEquals(3, Nombres.compte(" 3 "));
        assertNull(Nombres.compte("0"));
        assertNull(Nombres.compte("2.5"));
    }

    /** Un montant que le staff ne peut pas donner : il ferait un chèque inutilisable, ou perdu à l'encaissement. */
    @Test
    void montantDonneParLeStaff() {
        assertEquals(1500.5, SHWithdraw.montantDonne("1500,5", false));
        assertEquals(1500, SHWithdraw.montantDonne("1500,5", true));
        for (String faux : new String[]{"NaN", "Infinity", "-Infinity", "1e400", "-5", "0", "abc", "", "1e13"}) {
            assertEquals(-1, SHWithdraw.montantDonne(faux, false), faux);
        }
        assertEquals(-1, SHWithdraw.montantDonne("0,5", true));
    }

    /** Une pile de chèques vaut exactement la somme de ses chèques. */
    @Test
    void totalDUnePile() {
        assertEquals(6140.8, Nombres.total(95.95, 64));
        assertEquals(950, Nombres.total(950, 1));
        assertEquals(60_800_000, Nombres.total(950_000, 64));
        assertEquals(0.3, Nombres.total(0.1, 3));
        assertEquals("6 140,80", Nombres.montant(Nombres.total(95.95, 64)));
    }

    @Test
    void montantsRecents() {
        long[] l = MontantsRecents.ajouter(new long[0], 5000, 3);
        assertArrayEquals(new long[]{5000}, l);
        l = MontantsRecents.ajouter(MontantsRecents.ajouter(l, 10_000, 3), 50_000, 3);
        assertArrayEquals(new long[]{50_000, 10_000, 5000}, l);
        // déjà là : il repasse en tête, sans doublon
        assertArrayEquals(new long[]{5000, 50_000, 10_000}, MontantsRecents.ajouter(l, 5000, 3));
        // plein : le plus ancien part ; maximum abaissé : la liste suit
        assertArrayEquals(new long[]{7, 50_000, 10_000}, MontantsRecents.ajouter(l, 7, 3));
        assertArrayEquals(new long[]{7}, MontantsRecents.ajouter(l, 7, 1));
    }

    @Test
    void ecritureDesNombres() {
        assertEquals("0", Nombres.entier(0));
        assertEquals("999", Nombres.entier(999));
        assertEquals("1 000", Nombres.entier(1000));
        assertEquals("12 345 678", Nombres.entier(12_345_678));
        assertEquals("-1 500", Nombres.entier(-1500));
        assertEquals("1 500", Nombres.montant(1500));
        assertEquals("1 500,50", Nombres.montant(1500.5));
        assertEquals("96,90", Nombres.montant(96.9));
        assertEquals("999,90", Nombres.montant(999.9));
    }
}

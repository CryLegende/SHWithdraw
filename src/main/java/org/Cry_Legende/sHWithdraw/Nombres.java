package org.Cry_Legende.sHWithdraw;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nombres des messages et des menus : « 1 500 », « 2,50 » (espace normale entre les milliers, la police du jeu ne dessine
 * pas l'espace fine du format français de Java), et lecture de ce que le joueur écrit dans un dialogue.
 */
final class Nombres {

    private static final Pattern MONTANT = Pattern.compile("^([0-9]+(?:[.,][0-9]+)?)\\s*(k|m)?$");
    private static final Pattern NIVEAUX = Pattern.compile("^([0-9]{1,6})\\s*(l|lvl|lvls|niv|niveau|niveaux|level|levels)$");

    private Nombres() {
    }

    /** « 1 234 567 ». */
    static String entier(long n) {
        String s = Long.toString(Math.abs(n));
        StringBuilder sb = new StringBuilder(s.length() + s.length() / 3 + 1);
        int tete = s.length() % 3;
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (i - tete) % 3 == 0) {
                sb.append(' ');
            }
            sb.append(s.charAt(i));
        }
        return n < 0 ? "-" + sb : sb.toString();
    }

    /** Entier sans décimales, sinon deux décimales après une virgule : « 1 500 », « 1 500,50 » (arrondi vers le bas). */
    static String montant(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return "0";
        }
        BigDecimal b = BigDecimal.valueOf(v).setScale(2, RoundingMode.DOWN);
        long entier = b.setScale(0, RoundingMode.DOWN).longValueExact();
        int centimes = b.subtract(BigDecimal.valueOf(entier)).abs().movePointRight(2).intValue();
        String debut = entier == 0 && v < 0 ? "-0" : entier(entier);
        return centimes == 0 ? debut : debut + "," + (centimes < 10 ? "0" : "") + centimes;
    }

    /** Valeur de « nombre » chèques pareils, calculée en décimal (6 140,8 et non 6 140,799999999999). */
    static double total(double valeur, int nombre) {
        return BigDecimal.valueOf(valeur).multiply(BigDecimal.valueOf(nombre)).doubleValue();
    }

    /**
     * Points d'EXP écrits par le joueur : « 1000 », « 1 000 », « 1.000 », « 1k », « 1,5k », « 2m ». Null si illisible, nul,
     * négatif ou plus grand que {@code max}.
     */
    static Long points(String texte, long max) {
        if (texte == null) {
            return null;
        }
        String t = texte.trim().toLowerCase(Locale.ROOT).replace(" ", "").replace(" ", "");
        // séparateurs de milliers : espaces, ou points/virgules suivis d'exactement trois chiffres (sans k/m)
        t = t.replaceAll("(?<=[0-9])\\s+(?=[0-9]{3}(?![0-9]))", "");
        if (t.matches("^[0-9]{1,3}([.,][0-9]{3})+$")) {
            t = t.replaceAll("[.,]", "");
        }
        Matcher m = MONTANT.matcher(t);
        if (!m.matches()) {
            return null;
        }
        BigDecimal v;
        try {
            v = new BigDecimal(m.group(1).replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
        if ("k".equals(m.group(2))) {
            v = v.movePointRight(3);
        } else if ("m".equals(m.group(2))) {
            v = v.movePointRight(6);
        }
        v = v.setScale(0, RoundingMode.DOWN);
        if (v.signum() <= 0 || v.compareTo(BigDecimal.valueOf(max)) > 0) {
            return null;
        }
        return v.longValueExact();
    }

    /** Nombre de niveaux écrit « 30l », « 30 niveaux », « 30 lvl » ; null sinon. */
    static Integer niveaux(String texte) {
        if (texte == null) {
            return null;
        }
        Matcher m = NIVEAUX.matcher(texte.trim().toLowerCase(Locale.ROOT));
        if (!m.matches()) {
            return null;
        }
        int n = Integer.parseInt(m.group(1));
        return n > 0 ? n : null;
    }

    /** Nombre entier positif (nombre de bouteilles) ; null sinon. */
    static Integer compte(String texte) {
        if (texte == null) {
            return null;
        }
        String t = texte.trim();
        if (!t.matches("^[0-9]{1,4}$")) {
            return null;
        }
        int n = Integer.parseInt(t);
        return n > 0 ? n : null;
    }
}

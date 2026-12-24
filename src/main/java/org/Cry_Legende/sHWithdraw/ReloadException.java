package org.Cry_Legende.sHWithdraw;

import org.Cry_Legende.socle.FichierConfig;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fichier YAML illisible pendant un reload : nom du fichier, ligne et problème en français, sans rien appliquer.
 */
final class ReloadException extends Exception {

    private static final Pattern LIGNE = Pattern.compile("ligne (\\d+) : (.*)", Pattern.DOTALL);

    private final String file;
    private final String line;
    private final String problem;

    ReloadException(String file, Exception error) {
        super(file + " : " + detail(error), error);
        Matcher m = LIGNE.matcher(detail(error));
        boolean found = m.matches();
        this.file = file;
        this.line = found ? m.group(1) : "?";
        this.problem = found ? m.group(2) : detail(error);
    }

    /** Lit un fichier YAML sans rien appliquer. Fichier absent : configuration vide. */
    static YamlConfiguration read(File file) throws ReloadException {
        try {
            return FichierConfig.lire(file.toPath());
        } catch (IOException | InvalidConfigurationException e) {
            throw new ReloadException(file.getName(), e);
        }
    }

    /** « ligne 12 : un guillemet ouvert et jamais refermé », sans le nom du fichier que la phrase donne déjà. */
    static String detail(Exception error) {
        Throwable clear = error instanceof InvalidConfigurationException && error.getCause() != null ? error.getCause() : error;
        return clear.getMessage() == null ? clear.getClass().getSimpleName() : clear.getMessage();
    }

    String file() {
        return file;
    }

    String line() {
        return line;
    }

    String problem() {
        return problem;
    }
}

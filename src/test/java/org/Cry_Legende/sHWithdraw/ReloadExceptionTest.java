package org.Cry_Legende.sHWithdraw;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReloadExceptionTest {

    /** Ce que lit le staff après /shwithdraw reload : le fichier, la ligne et le problème, chacun à sa place dans le message. */
    @Test
    void unFichierIllisibleDitSaLigneEtLeProbleme(@TempDir Path dossier) throws Exception {
        Path f = dossier.resolve("messages.yml");
        Files.writeString(f, "recharge: 'fait'\nreload-failed: 'raté\n");
        ReloadException e = assertThrows(ReloadException.class, () -> ReloadException.read(f.toFile()));
        assertEquals("messages.yml", e.file());
        assertEquals("2", e.line());
        assertEquals("un guillemet ouvert et jamais refermé", e.problem());
        assertEquals("messages.yml : ligne 2 : un guillemet ouvert et jamais refermé", e.getMessage());
    }

    @Test
    void unFichierPasEnUtf8EstDit(@TempDir Path dossier) throws IOException {
        Path f = dossier.resolve("config.yml");
        Files.write(f, "nom: 'Chèque'\n".getBytes(StandardCharsets.ISO_8859_1));
        ReloadException e = assertThrows(ReloadException.class, () -> ReloadException.read(f.toFile()));
        assertEquals("?", e.line());
        assertTrue(e.problem().startsWith("pas enregistré en UTF-8"), e.problem());
    }

    @Test
    void unFichierAbsentEstVide(@TempDir Path dossier) throws ReloadException {
        assertTrue(ReloadException.read(dossier.resolve("menus.yml").toFile()).getKeys(false).isEmpty());
    }
}

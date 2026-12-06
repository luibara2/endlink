package org.endstone.proxy.maintenance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackendMaintenanceTest {
    @TempDir
    Path directory;

    @Test
    void aBackendInMaintenanceRefusesEveryoneButTheBypass() {
        BackendMaintenance maintenance = new BackendMaintenance(null, null);
        maintenance.bypass((xuid, name) -> name.equals("Admin"));
        maintenance.enable("skygen", "");

        assertFalse(maintenance.mayEnter("1", "Steve", "skygen"));
        assertTrue(maintenance.mayEnter("2", "Admin", "skygen"));
        assertTrue(maintenance.mayEnter("1", "Steve", "hub"), "other backends are untouched");
    }

    @Test
    void theDefaultMessageNamesTheServerAndACustomOneReplacesIt() {
        BackendMaintenance maintenance = new BackendMaintenance(null, null);
        maintenance.enable("skygen", "");
        maintenance.enable("afk", "Back at 18:00");

        assertEquals("skygen is under maintenance. Please try again later.", maintenance.messageFor("skygen"));
        assertEquals("Back at 18:00", maintenance.messageFor("afk"));
        assertEquals("", maintenance.messageFor("hub"));
    }

    @Test
    void namesAreMatchedIgnoringCase() {
        BackendMaintenance maintenance = new BackendMaintenance(null, null);
        maintenance.enable("SkyGen", "");

        assertTrue(maintenance.isUnderMaintenance("skygen"));
        assertTrue(maintenance.disable("SKYGEN"));
        assertFalse(maintenance.isUnderMaintenance("skygen"));
    }

    @Test
    void stateSurvivesARestartIncludingMultilineMessages() {
        Path file = directory.resolve("maintenance-servers.tsv");
        new BackendMaintenance(file, null).enable("skygen", "Updating\nBack soon");

        BackendMaintenance reloaded = new BackendMaintenance(file, null);

        assertTrue(reloaded.isUnderMaintenance("skygen"));
        assertEquals("Updating\nBack soon", reloaded.messageFor("skygen"));
    }

    @Test
    void endingMaintenanceIsAlsoRemembered() {
        Path file = directory.resolve("maintenance-servers.tsv");
        BackendMaintenance maintenance = new BackendMaintenance(file, null);
        maintenance.enable("skygen", "");
        maintenance.disable("skygen");

        assertTrue(new BackendMaintenance(file, null).backends().isEmpty());
    }
}

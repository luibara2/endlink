package org.endstone.proxy.moderation;

import org.endstone.proxy.plugin.Moderation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProxyModerationTest {
    @TempDir
    Path directory;

    @Test
    void aBanMatchesByXuidOrByName() {
        ProxyModeration moderation = new ProxyModeration(null);
        moderation.ban("2535", "Steve", "griefing", "console", 0);

        assertTrue(moderation.banOf("2535", "Other").isPresent(), "the XUID alone identifies the player");
        assertTrue(moderation.banOf("", "steve").isPresent(), "the name alone identifies them, ignoring case");
        assertTrue(moderation.banOf("9999", "Alex").isEmpty());
    }

    @Test
    void aBanPlacedByNameCatchesThePlayerOnceTheirXuidIsKnown() {
        ProxyModeration moderation = new ProxyModeration(null);
        moderation.ban("", "Steve", "", "console", 0);

        assertTrue(moderation.banOf("2535", "Steve").isPresent());
    }

    @Test
    void aTimedBanExpiresAndIsForgotten() {
        AtomicLong now = new AtomicLong(1_000);
        ProxyModeration moderation = new ProxyModeration(null, now::get);
        moderation.ban("1", "Steve", "spam", "console", 60_000);

        assertTrue(moderation.banOf("1", "Steve").isPresent());
        now.set(1_000 + 60_000);
        assertTrue(moderation.banOf("1", "Steve").isEmpty());
        assertTrue(moderation.bans().isEmpty());
    }

    @Test
    void bansAndMutesAreSeparateLists() {
        ProxyModeration moderation = new ProxyModeration(null);
        moderation.mute("1", "Steve", "", "console", 0);

        assertTrue(moderation.muteOf("1", "Steve").isPresent());
        assertTrue(moderation.banOf("1", "Steve").isEmpty());
        assertTrue(moderation.unmute("Steve"));
        assertFalse(moderation.unmute("Steve"));
    }

    @Test
    void entriesSurviveARestartWithTabsAndNewlinesInTheReason() {
        Path file = directory.resolve("moderation.tsv");
        ProxyModeration first = new ProxyModeration(file);
        first.ban("7", "Steve", "line one\nline\ttwo \\ end", "[a teammate]", 0);

        Moderation.Entry loaded = new ProxyModeration(file).banOf("7", "").orElseThrow();

        assertEquals("line one\nline\ttwo \\ end", loaded.reason());
        assertEquals("Steve", loaded.name());
        assertTrue(loaded.permanent());
    }

    @Test
    void unbanRemovesTheEntryFromDisk() {
        Path file = directory.resolve("moderation.tsv");
        ProxyModeration first = new ProxyModeration(file);
        first.ban("7", "Steve", "x", "console", 0);
        assertTrue(first.unban("steve"));

        assertTrue(new ProxyModeration(file).bans().isEmpty());
    }

    @Test
    void theBanListenerRunsSoOnlinePlayersCanBeRemoved() {
        ProxyModeration moderation = new ProxyModeration(null);
        StringBuilder seen = new StringBuilder();
        moderation.onBan(entry -> seen.append(entry.name()));
        moderation.ban("1", "Steve", "", "console", 0);

        assertEquals("Steve", seen.toString());
    }

    @Test
    void durationsParse() {
        assertEquals(5 * 3_600_000L, Moderation.parseDuration("5h"));
        assertEquals(90 * 60_000L, Moderation.parseDuration("90m"));
        assertEquals(86_400_000L + 12 * 3_600_000L, Moderation.parseDuration("1d12h"));
        assertEquals(0L, Moderation.parseDuration("perm"));
        assertNull(Moderation.parseDuration("griefing"));
        assertNull(Moderation.parseDuration("5"));
        assertNull(Moderation.parseDuration(""));
    }

    @Test
    void theBanMessageNamesTheReasonAndTimeRemaining() {
        AtomicLong now = new AtomicLong(0);
        ProxyModeration moderation = new ProxyModeration(null, now::get);
        Moderation.Entry entry = moderation.ban("1", "Steve", "griefing", "console", 5 * 3_600_000L + 60_000);
        now.set(60_000);

        String text = entry.describe(now.get());

        assertTrue(text.contains("banned"), text);
        assertTrue(text.contains("Reason: griefing"), text);
        assertTrue(text.contains("Time remaining: 5h"), text);
    }

    @Test
    void aPermanentBanSaysSo() {
        ProxyModeration moderation = new ProxyModeration(null);
        String text = moderation.ban("1", "Steve", "", "console", 0).describe(0);

        assertTrue(text.contains("Permanent"), text);
        assertTrue(text.contains("No reason given"), text);
    }

    @Test
    void mutedCommandsAreConfigurable() {
        ProxyModeration moderation = new ProxyModeration(null);
        assertTrue(moderation.isMutedCommand("msg"));
        assertTrue(moderation.isMutedCommand("ME"));
        moderation.mutedCommands(java.util.Set.of("tpa"));
        assertTrue(moderation.isMutedCommand("tpa"));
        assertFalse(moderation.isMutedCommand("msg"));
    }
}

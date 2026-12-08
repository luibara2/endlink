package org.endstone.proxy.protocol.block;

import org.cloudburstmc.math.vector.Vector3i;
import org.endstone.proxy.protocol.ModernClientTo2225Translator;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RepeaterLocksTest {

    private static final Vector3i AT = Vector3i.from(15, 64, 5);
    private static final int REPEATER = RepeaterLocks.repeaterId(false, "south", 0, false);
    private static final int LOCKED = RepeaterLocks.repeaterId(false, "south", 0, true);

    @Test
    void aPoweredComparatorBesideItLocksARepeaterAcrossAChunkBorder() {
        RepeaterLocks locks = new RepeaterLocks();
        assertEquals(List.of(), locks.block(AT, REPEATER));

        List<RepeaterLocks.Correction> placed =
                locks.block(AT.add(1, 0, 0), RepeaterLocks.poweredComparatorId("east", true, false));
        assertEquals(List.of(new RepeaterLocks.Correction(AT, LOCKED)), placed);

        assertEquals(List.of(new RepeaterLocks.Correction(AT, REPEATER)), locks.block(AT.add(1, 0, 0), 0));
    }

    @Test
    void aDiodeFacingAwayDoesNotLock() {
        RepeaterLocks locks = new RepeaterLocks();
        locks.block(AT, REPEATER);
        assertEquals(List.of(), locks.block(AT.add(1, 0, 0), RepeaterLocks.repeaterId(true, "west", 0, false)));
    }

    @Test
    void theIdsAreTheOnesTheTranslatorProduces() {
        assertEquals(REPEATER, ModernClientTo2225Translator.blocks().upgrade().toNewer(
                ModernClientTo2225Translator.blocks().upgrade().toOlder(LOCKED)));
        assertEquals(3866289516L, Integer.toUnsignedLong(REPEATER));
        assertEquals(1466236357L, Integer.toUnsignedLong(LOCKED));
    }
}

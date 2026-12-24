package pers.neige.mobs.entity;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.val;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MobEncounterTest {
    @Test
    void reparentingWithinFullFamilyHandsOffTheSlotToTheNewLink() {
        val family = new AtomicInteger(32);
        val previous = new MobEncounter.Bond(UUID.randomUUID(), null, family, 1, false);
        assertTrue(MobEncounter.reserveSlots(family, family, previous, 2));
        previous.release();
        assertTrue(previous.released);
        assertEquals(32, family.get());
        assertFalse(MobEncounter.reserveSlots(family, family, previous, 2));
    }

    @Test
    void rejectingAnOversizedTransferKeepsTheOriginalLink() {
        val family = new AtomicInteger(31);
        val old = new AtomicInteger(2);
        val previous = new MobEncounter.Bond(UUID.randomUUID(), null, old, 1, true);
        assertFalse(MobEncounter.reserveSlots(family, old, previous, 2));
        assertFalse(previous.released);
        assertEquals(31, family.get());
        assertEquals(2, old.get());
    }

    @Test
    void rejoiningAfterParentRetiresReclaimsOnlyTheReleasedSlot() {
        val family = new AtomicInteger(32);
        val previous = new MobEncounter.Bond(UUID.randomUUID(), null, family, 2, false);
        previous.release();
        assertTrue(MobEncounter.reserveSlots(family, family, previous, 2));
        previous.release();
        assertEquals(32, family.get());
        assertFalse(MobEncounter.reserveSlots(family, null, null, 1));
    }
}

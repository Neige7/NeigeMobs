package pers.neige.mobs.entity;

import lombok.val;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SkillClockTest {
    @Test
    void sequentialRefillPreservesProgressAndSkipsIdleTime() {
        val state = new SkillClock(3, 10);
        assertTrue(state.consume(2));
        assertTrue(state.consume(4));
        assertEquals(0, state.read("cooldown", 5));
        assertEquals(7, state.read("recharge", 5));
        assertTrue(state.consume(6));
        assertFalse(state.consume(11));
        assertEquals(1, state.read("cooldown", 11));
        assertTrue(state.consume(12));
        assertEquals(2, state.read("charges", 41));
        assertEquals(3, state.read("charges", 1_000_000));
        assertTrue(state.consume(1_000_001));
        assertEquals(10, state.read("recharge", 1_000_001));
    }

    @Test
    void grantingChargesDoesNotRemoveALockOrExtendAnEarlierRecharge() {
        val state = new SkillClock(2, 5);
        assertTrue(state.consume(0));
        assertTrue(state.consume(1));
        state.lock(2, 12);
        state.add(3, 1);
        assertEquals(2, state.read("recharge", 3));
        assertFalse(state.consume(5));
        assertEquals(2, state.read("charges", 5));
        assertEquals(9, state.read("cooldown", 5));
        state.lock(6, 0);
        assertTrue(state.consume(6));
        state.add(7, 20);
        assertEquals(2, state.read("charges", 7));
        assertEquals(0, state.read("recharge", 7));
    }
}

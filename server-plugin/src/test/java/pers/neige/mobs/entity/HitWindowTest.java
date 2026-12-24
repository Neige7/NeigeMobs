package pers.neige.mobs.entity;

import java.util.UUID;
import lombok.val;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HitWindowTest {
    @Test
    void immunityIsHalfOpenAndScopedToOneGroupAndOneTarget() {
        val hits = new HitWindow();
        val target = new UUID(1, 1);
        assertTrue(hits.permits("bolt", target, 0));
        hits.record("bolt", target, 0, 2000);
        assertFalse(hits.permits("bolt", target, 1900));
        assertTrue(hits.permits("other", target, 1900));
        assertTrue(hits.permits("bolt", new UUID(2, 2), 1900));
        assertTrue(hits.permits("bolt", target, 2000));
    }
}

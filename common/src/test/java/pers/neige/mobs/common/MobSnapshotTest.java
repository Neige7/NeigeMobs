package pers.neige.mobs.common;

import java.util.Arrays;
import java.util.UUID;
import lombok.val;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MobSnapshotTest {
    @Test
    void roundTripKeepsOwnerPhaseAndLevel() {
        val id = UUID.randomUUID();
        val first = new MobSnapshot(id, "ruins:guardian", 1, 3.5, UUID.randomUUID());
        val next = first.withPhase(2).withLevel(4);
        assertEquals(first.getGeneration(), next.getGeneration());
        assertEquals(next, MobSnapshot.decode(id, next.encode()));
        assertEquals(1, first.getPhase());
        assertEquals(3.5, first.getLevel());
        assertThrows(IllegalArgumentException.class, () -> next.withPhase(0));
        assertThrows(IllegalArgumentException.class, () -> first.withLevel(0));
        assertThrows(IllegalArgumentException.class, () -> new MobSnapshot(id, "not a mob", 1));
    }

    @Test
    void refusesCopiesTruncationCorruptionAndUnknownVersions() {
        val id = UUID.randomUUID();
        val bytes = new MobSnapshot(id, "ruins:guardian", 2).encode();
        assertThrows(IllegalArgumentException.class, () -> MobSnapshot.decode(UUID.randomUUID(), bytes));
        for (int i = 0; i < bytes.length; ++i) {
            val prefix = Arrays.copyOf(bytes, i);
            assertThrows(IllegalArgumentException.class, () -> MobSnapshot.decode(id, prefix));
            val corrupt = bytes.clone();
            corrupt[i] ^= 1;
            assertThrows(IllegalArgumentException.class, () -> MobSnapshot.decode(id, corrupt));
        }
    }

    @Test
    void readsLegacyVersionWithDefaultLevel() {
        val id = UUID.randomUUID();
        val type = "ruins:guardian".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        val data = java.nio.ByteBuffer.allocate(Integer.BYTES * 2 + Long.BYTES * 2 + type.length);
        data.putInt(1).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).putInt(3).put(type);
        val bytes = java.util.Arrays.copyOf(data.array(), data.array().length + Integer.BYTES);
        val crc = new java.util.zip.CRC32();
        crc.update(bytes, 0, bytes.length - Integer.BYTES);
        java.nio.ByteBuffer.wrap(bytes, bytes.length - Integer.BYTES, Integer.BYTES).putInt((int) crc.getValue());
        val restored = MobSnapshot.decode(id, bytes);
        assertEquals(3, restored.getPhase());
        assertEquals(1.0, restored.getLevel());
        assertEquals(MobSnapshot.INITIAL_GENERATION, restored.getGeneration());
    }

    @Test
    void readsVersionTwoBeforeAnyRemoval() {
        val id = UUID.randomUUID();
        val type = "ruins:sentry".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        val data = java.nio.ByteBuffer.allocate(36 + type.length);
        data.putInt(2).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
        data.putInt(2).putDouble(3.5).put(type);
        val crc = new java.util.zip.CRC32();
        crc.update(data.array(), 0, data.position());
        data.putInt((int) crc.getValue());
        assertEquals(new MobSnapshot(id, "ruins:sentry", 2, 3.5), MobSnapshot.decode(id, data.array()));
    }
}

package pers.neige.mobs.common.network;

import java.util.Arrays;
import java.util.UUID;
import lombok.val;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HelloPacketTest {
    @Test
    void repliesOnlyToRequestsAndPreservesTheConnectionId() {
        val id = UUID.randomUUID();
        val request = new HelloPacket(id, false);
        val bytes = request.encode();
        assertEquals(HelloPacket.SIZE, bytes.length);
        assertEquals(request, HelloPacket.decode(bytes));
        val response = HelloPacket.replyTo(bytes);
        assertNotNull(response);
        assertEquals(new HelloPacket(id, true), HelloPacket.decode(response));
        assertNull(HelloPacket.replyTo(response));
    }

    @Test
    void malformedAndUnsupportedFramesAreIgnored() {
        val frame = new HelloPacket(UUID.randomUUID(), false).encode();
        for (int length = 0; length < frame.length; length++) {
            assertNull(HelloPacket.replyTo(Arrays.copyOf(frame, length)));
        }
        assertNull(HelloPacket.decode(Arrays.copyOf(frame, frame.length + 1)));
        frame[1] = 2;
        assertNull(HelloPacket.decode(frame));
        frame[1] = 0;
        frame[0]++;
        assertNull(HelloPacket.replyTo(frame));
    }
}

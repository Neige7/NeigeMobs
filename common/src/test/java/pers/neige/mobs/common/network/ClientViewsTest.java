package pers.neige.mobs.common.network;

import java.util.Arrays;
import java.util.UUID;
import lombok.val;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientViewsTest {
    @Test
    void rejectsInvalidTextAndBoundariesWithoutChangingTheRegistry() {
        val views = new ClientViews();
        val session = UUID.randomUUID();
        val id = UUID.randomUUID();
        views.receive(new HelloPacket(session, false).encode());
        val state = new ViewPacket(ViewPacket.SET, session, id, 2, "a".repeat(128), "雷".repeat(256));
        views.receive(state.encode());
        assertEquals(state, views.get(id));
        val corrupt = state.encode();
        corrupt[42] = (byte) 0xff;
        views.receive(corrupt);
        views.receive(new ViewPacket(ViewPacket.SET, session, id, 0, "a:b", "").encode());
        assertEquals(state, views.get(id));
        assertThrows(IllegalArgumentException.class, () ->
                new ViewPacket(ViewPacket.SET, session, id, 1, "a:b", "雷".repeat(257)).encode());
        views.disconnect();
        assertEquals(0, views.size());
    }

    @Test
    void onlyNegotiatedConnectionCanChangeOrQueryState() {
        val views = new ClientViews();
        val player = UUID.randomUUID();
        val mob = UUID.randomUUID();
        val data = new ViewPacket(ViewPacket.SET, player, mob, 2, "a:guard", "注意落雷").encode();
        assertNull(views.receive(data));
        assertEquals(0, views.size());
        val ready = views.receive(new HelloPacket(player, false).encode());
        assertEquals(ViewPacket.READY, ViewPacket.decode(ready).getOp());
        views.receive(data);
        assertEquals("注意落雷", views.get(mob).getWarning());
        val query = ViewPacket.control(ViewPacket.QUERY, player, mob).encode();
        assertEquals(2, ViewPacket.decode(views.receive(query)).getPhase());
        views.receive(ViewPacket.control(ViewPacket.CLEAR, player, mob).encode());
        assertEquals(0, ViewPacket.decode(views.receive(query)).getPhase());
        views.receive(data);
        views.receive(new HelloPacket(UUID.randomUUID(), false).encode());
        assertNull(views.receive(query));
        views.receive(data);
        assertEquals(0, views.size());
        views.disconnect();
        assertNull(ViewPacket.decode(Arrays.copyOf(data, 40)));
        assertNull(ViewPacket.decode(new byte[ViewPacket.MAX + 1]));
    }
}

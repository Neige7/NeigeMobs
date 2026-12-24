package pers.neige.mobs.common.network;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;

/** 客户端逻辑实体表，不保留客户端世界、实体或玩家引用。 */
public final class ClientViews {
    public static final @NonNull ClientViews INSTANCE = new ClientViews();
    private final @NonNull Map<UUID, ViewPacket> views = new HashMap<>();
    private @Nullable UUID connection;

    public synchronized void disconnect() {
        connection = null;
        views.clear();
    }

    public synchronized @Nullable ViewPacket get(@NonNull UUID id) {
        return views.get(id);
    }

    public synchronized int size() {
        return views.size();
    }

    public synchronized byte @Nullable [] receive(byte @NonNull [] data) {
        val hello = HelloPacket.decode(data);
        if (hello != null && !hello.isResponse()) {
            if (!hello.getConnectionId().equals(connection)) disconnect();
            connection = hello.getConnectionId();
            return ViewPacket.control(ViewPacket.READY, connection, connection).encode();
        }
        val packet = ViewPacket.decode(data);
        if (packet == null || !packet.getConnection().equals(connection)) return null;
        val id = packet.getEntity();
        switch (packet.getOp()) {
            case ViewPacket.SET -> {
                if (views.size() < 4096 || views.containsKey(id)) views.put(id, packet);
            }
            case ViewPacket.CLEAR -> views.remove(id);
            case ViewPacket.QUERY -> {
                val view = views.get(id);
                return view == null ? ViewPacket.control(ViewPacket.REPORT, connection, id).encode()
                        : new ViewPacket(ViewPacket.REPORT, connection, id, view.getPhase(), view.getType(), view.getWarning()).encode();
            }
        }
        return null;
    }
}

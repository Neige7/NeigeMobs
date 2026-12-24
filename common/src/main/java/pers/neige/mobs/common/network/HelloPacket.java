package pers.neige.mobs.common.network;

import java.nio.ByteBuffer;
import java.util.UUID;
import lombok.NonNull;
import lombok.Value;
import lombok.val;
import org.jetbrains.annotations.Nullable;

/** 每次登录使用新的标识，回包只说明客户端支持本版协议。 */
@Value
public class HelloPacket {
    public static final @NonNull String MOD_ID = "neigemobs";
    public static final @NonNull String CHANNEL = MOD_ID + ":hello";
    public static final int VERSION = 1;
    public static final int SIZE = 2 + 2 * Long.BYTES;
    private static final byte REQUEST = 0;
    private static final byte RESPONSE = 1;

    @NonNull UUID connectionId;
    boolean response;

    public byte @NonNull [] encode() {
        return ByteBuffer.allocate(SIZE)
                .put((byte) VERSION)
                .put(response ? RESPONSE : REQUEST)
                .putLong(connectionId.getMostSignificantBits())
                .putLong(connectionId.getLeastSignificantBits())
                .array();
    }

    public static @Nullable HelloPacket decode(byte @NonNull [] data) {
        if (data.length != SIZE || data[0] != VERSION) return null;
        if (data[1] != REQUEST && data[1] != RESPONSE) return null;
        val input = ByteBuffer.wrap(data, 2, SIZE - 2);
        return new HelloPacket(new UUID(input.getLong(), input.getLong()), data[1] == RESPONSE);
    }

    public static byte @Nullable [] replyTo(byte @NonNull [] data) {
        val hello = decode(data);
        if (hello == null || hello.isResponse()) return null;
        return new HelloPacket(hello.getConnectionId(), true).encode();
    }
}

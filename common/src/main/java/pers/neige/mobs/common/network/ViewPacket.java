package pers.neige.mobs.common.network;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import lombok.NonNull;
import lombok.Value;
import lombok.val;
import org.jetbrains.annotations.Nullable;

/** 在 v1 握手后协商。不同于旧版定长问候帧，包含本次连接的 UUID。 */
@Value
public class ViewPacket {
    public static final int MAX = 1024;
    public static final int READY = 0, SET = 1, CLEAR = 2, QUERY = 3, REPORT = 4;
    private static final int MAGIC = 0x4e4d5601;
    int op;
    @NonNull UUID connection;
    @NonNull UUID entity;
    int phase;
    @NonNull String type;
    @NonNull String warning;

    public static @NonNull ViewPacket control(int op, @NonNull UUID connection, @NonNull UUID id) {
        return new ViewPacket(op, connection, id, 0, "", "");
    }

    public byte @NonNull [] encode() {
        val name = type.getBytes(StandardCharsets.UTF_8);
        val text = warning.getBytes(StandardCharsets.UTF_8);
        if (name.length > 128 || text.length > 768 || phase < 0 || op < READY || op > REPORT) {
            throw new IllegalArgumentException("BAD_VIEW_PACKET");
        }
        return ByteBuffer.allocate(42 + name.length + text.length).putInt(MAGIC).put((byte) op)
                .putLong(connection.getMostSignificantBits()).putLong(connection.getLeastSignificantBits())
                .putLong(entity.getMostSignificantBits()).putLong(entity.getLeastSignificantBits())
                .putInt(phase).put((byte) name.length).put(name).put(text).array();
    }

    public static @Nullable ViewPacket decode(byte @NonNull [] data) {
        if (data.length < 42 || data.length > MAX) return null;
        val input = ByteBuffer.wrap(data);
        if (input.getInt() != MAGIC) return null;
        int op = Byte.toUnsignedInt(input.get());
        if (op > REPORT) return null;
        val connection = new UUID(input.getLong(), input.getLong());
        val id = new UUID(input.getLong(), input.getLong());
        int phase = input.getInt(), length = Byte.toUnsignedInt(input.get());
        if (phase < 0 || length > 128 || length > input.remaining() || input.remaining() - length > 768) return null;
        if (op == SET && (phase == 0 || length == 0)) return null;
        if (op != SET && op != REPORT && (phase != 0 || input.hasRemaining())) return null;
        try {
            val decoder = StandardCharsets.UTF_8.newDecoder();
            val name = decoder.decode(input.slice(input.position(), length)).toString();
            input.position(input.position() + length);
            val text = decoder.decode(input).toString();
            return new ViewPacket(op, connection, id, phase, name, text);
        } catch (CharacterCodingException error) {
            return null;
        }
    }
}

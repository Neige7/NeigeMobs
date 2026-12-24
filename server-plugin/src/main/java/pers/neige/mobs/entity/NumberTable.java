package pers.neige.mobs.entity;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import lombok.Getter;
import lombok.NonNull;
import lombok.val;
import org.jetbrains.annotations.Nullable;
import pers.neige.mobs.entity.MobVariables.Value;

/** 保存有界标量和元数据。时间由调用方传入，读取、写入和恢复使用同一到期规则。 */
final class NumberTable {
    private static final int VERSION = 2;
    private static final int LEGACY_VERSION = 1;
    private static final int LIMIT = 128;
    private static final int HEADER = 4 + 16 + 16 + 2 + 4;
    // 每个 UTF-16 代码单元最多编码为三个 UTF-8 字节。
    private static final int TEXT_LIMIT = Value.TEXT_LIMIT * 3;
    private static final int MAX_ENTRY_BYTES = 1 + 128 + 1 + 1 + 2 + TEXT_LIMIT + Long.BYTES;
    private static final @NonNull Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private final @NonNull Map<String, Value> values = new LinkedHashMap<>();
    @Getter private boolean dirty;

    @Nullable Value get(@NonNull String name, long now) {
        val entry = values.get(name);
        if (entry != null && entry.expired(now)) {
            remove(name);
            return null;
        }
        return entry;
    }

    boolean remove(@NonNull String name) {
        val old = values.remove(name);
        if (old == null) return false;
        if (!old.getLifetime().equals("instance")) dirty = true;
        return true;
    }

    void put(@NonNull String name, @NonNull Value value, long now) {
        if (values.size() >= LIMIT && !values.containsKey(name)) {
            purge(now);
            if (values.size() >= LIMIT) throw new IllegalStateException("VARIABLE_LIMIT " + LIMIT);
        }
        val old = values.put(name, value);
        if (!value.getLifetime().equals("instance") || old != null && !old.getLifetime().equals("instance")) dirty = true;
    }

    private void purge(long now) {
        if (values.values().removeIf(value -> value.expired(now))) dirty = true;
    }

    void saved() {
        dirty = false;
    }

    byte @Nullable [] encode(@NonNull UUID owner, @NonNull UUID session, long now) {
        purge(now);
        int length = HEADER;
        int count = 0;
        for (val entry : values.entrySet()) {
            if (entry.getValue().getLifetime().equals("instance")) continue;
            count++;
            val value = entry.getValue();
            int payload = switch (value.getType()) {
                case "number" -> 8;
                case "boolean" -> 1;
                case "text" -> 2 + value.getText().getBytes(StandardCharsets.UTF_8).length;
                default -> throw new IllegalArgumentException("UNKNOWN_VARIABLE_TYPE " + value.getType());
            };
            length += 1 + entry.getKey().length() + 1 + 1 + payload + Long.BYTES;
        }
        if (count == 0) return null;
        val buffer = ByteBuffer.allocate(length);
        buffer.putInt(VERSION).putLong(owner.getMostSignificantBits()).putLong(owner.getLeastSignificantBits());
        buffer.putLong(session.getMostSignificantBits()).putLong(session.getLeastSignificantBits()).putShort((short) count);
        values.forEach((name, entry) -> {
            if (entry.getLifetime().equals("instance")) return;
            val key = name.getBytes(StandardCharsets.US_ASCII);
            buffer.put((byte) key.length).put(key);
            buffer.put((byte) (entry.getLifetime().equals("session") ? 1 : 2));
            buffer.put((byte) switch (entry.getType()) {
                case "number" -> 1;
                case "text" -> 2;
                case "boolean" -> 3;
                default -> throw new IllegalArgumentException("UNKNOWN_VARIABLE_TYPE " + entry.getType());
            });
            switch (entry.getType()) {
                case "number" -> buffer.putDouble(entry.getNumber());
                case "text" -> {
                    val text = entry.getText().getBytes(StandardCharsets.UTF_8);
                    buffer.putShort((short) text.length).put(text);
                }
                case "boolean" -> buffer.put((byte) (entry.isFlag() ? 1 : 0));
            }
            buffer.putLong(entry.getExpiresAt());
        });
        buffer.putInt(checksum(buffer.array()));
        return buffer.array();
    }

    static @NonNull NumberTable decode(byte @NonNull [] bytes, @NonNull UUID owner, @NonNull UUID session, long now) {
        if (bytes.length < HEADER || bytes.length > HEADER + LIMIT * MAX_ENTRY_BYTES) throw invalid();
        val buffer = ByteBuffer.wrap(bytes);
        int version = buffer.getInt();
        if (version != VERSION && version != LEGACY_VERSION) throw new IllegalArgumentException("VARIABLE_VERSION " + version);
        if (buffer.getInt(bytes.length - 4) != checksum(bytes)) throw invalid();
        if (!new UUID(buffer.getLong(), buffer.getLong()).equals(owner)) throw new IllegalArgumentException("VARIABLE_OWNER");
        boolean same = new UUID(buffer.getLong(), buffer.getLong()).equals(session);
        int count = Short.toUnsignedInt(buffer.getShort());
        if (count > LIMIT) throw invalid();
        val table = new NumberTable();
        buffer.limit(bytes.length - 4);
        try {
            for (int i = 0; i < count; i++) {
                int length = Byte.toUnsignedInt(buffer.get());
                if (length > 128 || length > buffer.remaining()) throw invalid();
                val name = new String(bytes, buffer.position(), length, StandardCharsets.US_ASCII);
                if (!ID.matcher(name).matches() || MobVariables.PHASE.equals(name)) throw invalid();
                buffer.position(buffer.position() + length);
                val lifetime = switch (buffer.get()) {
                    case 1 -> "session";
                    case 2 -> "persistent";
                    default -> throw invalid();
                };
                val entry = version == LEGACY_VERSION ? new Value(buffer.getDouble(), lifetime, buffer.getLong())
                        : decodeValue(buffer, lifetime);
                if (entry.getExpiresAt() < 0) throw invalid();
                if (table.values.putIfAbsent(name, entry) != null) throw invalid();
            }
        } catch (BufferUnderflowException e) {
            throw invalid();
        }
        if (buffer.hasRemaining()) throw invalid();
        table.dirty = table.values.values().removeIf(v -> v.expired(now) || !same && v.getLifetime().equals("session"));
        return table;
    }

    private static int checksum(byte @NonNull [] data) {
        val crc = new CRC32();
        crc.update(data, 0, data.length - 4);
        return (int) crc.getValue();
    }

    private static @NonNull IllegalArgumentException invalid() {
        return new IllegalArgumentException("INVALID_VARIABLE_SNAPSHOT");
    }

    private static @NonNull Value decodeValue(@NonNull ByteBuffer buffer, @NonNull String lifetime) {
        try {
            return switch (buffer.get()) {
                case 1 -> new Value(buffer.getDouble(), lifetime, buffer.getLong());
                case 2 -> {
                    int length = Short.toUnsignedInt(buffer.getShort());
                    if (length > TEXT_LIMIT) throw invalid();
                    val bytes = new byte[length];
                    buffer.get(bytes);
                    val value = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                    yield new Value(value, lifetime, buffer.getLong());
                }
                case 3 -> {
                    val flag = buffer.get();
                    if (flag != 0 && flag != 1) throw invalid();
                    yield new Value(flag == 1, lifetime, buffer.getLong());
                }
                default -> throw invalid();
            };
        } catch (BufferUnderflowException | IllegalArgumentException | java.nio.charset.CharacterCodingException error) {
            throw invalid();
        }
    }
}

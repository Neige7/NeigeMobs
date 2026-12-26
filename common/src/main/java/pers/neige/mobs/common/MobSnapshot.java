package pers.neige.mobs.common;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import lombok.NonNull;
import lombok.Value;
import lombok.With;
import lombok.val;

/** 附着于实体存档的怪物字段。世界负责保存位置、属性和乘骑树。 */
@Value
public class MobSnapshot {
    public static final int VERSION = 4;
    public static final @NonNull UUID INITIAL_GENERATION = new UUID(0, 0);
    private static final int HEADER_V1 = Integer.BYTES * 3 + Long.BYTES * 2;
    private static final int HEADER_V2 = HEADER_V1 + Double.BYTES;
    private static final int HEADER = HEADER_V2 + Long.BYTES * 2;
    private static final @NonNull Pattern TYPE = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    @NonNull UUID uuid;
    @NonNull String type;
    @With int phase;
    @With double level;
    @NonNull UUID generation;

    public MobSnapshot(@NonNull UUID uuid, @NonNull String type, int phase) {
        this(uuid, type, phase, 1.0);
    }

    public MobSnapshot(@NonNull UUID uuid, @NonNull String type, int phase, double level) {
        this(uuid, type, phase, level, INITIAL_GENERATION);
    }

    public static boolean validType(@NonNull String type) {
        return type.length() <= 128 && TYPE.matcher(type).matches();
    }

    public MobSnapshot(@NonNull UUID uuid, @NonNull String type, int phase, double level, @NonNull UUID generation) {
        if (!validType(type)) throw new IllegalArgumentException("INVALID_TYPE");
        if (phase < 1) throw new IllegalArgumentException("INVALID_PHASE");
        if (!Double.isFinite(level) || level <= 0 || level > Float.MAX_VALUE) throw new IllegalArgumentException("INVALID_LEVEL");
        this.uuid = uuid;
        this.type = type;
        this.phase = phase;
        this.level = level;
        this.generation = generation;
    }

    public byte @NonNull [] encode() {
        val name = type.getBytes(StandardCharsets.US_ASCII);
        val out = ByteBuffer.allocate(HEADER + name.length);
        out.putInt(VERSION).putLong(uuid.getMostSignificantBits()).putLong(uuid.getLeastSignificantBits());
        out.putInt(phase).putDouble(level).putLong(generation.getMostSignificantBits())
                .putLong(generation.getLeastSignificantBits()).put(name);
        out.putInt(checksum(out.array()));
        return out.array();
    }

    public static @NonNull MobSnapshot decode(@NonNull UUID owner, byte @NonNull [] data) {
        if (data.length < Integer.BYTES) throw new IllegalArgumentException("TRUNCATED");
        val in = ByteBuffer.wrap(data);
        val version = in.getInt();
        int header = switch (version) {
            case 1 -> HEADER_V1;
            case 2 -> HEADER_V2;
            case 3, VERSION -> HEADER;
            default -> throw new IllegalArgumentException("UNSUPPORTED_VERSION " + version);
        };
        if (data.length <= header || data.length > header + 128) throw new IllegalArgumentException("INVALID_SIZE");
        if (in.getInt(data.length - Integer.BYTES) != checksum(data)) throw new IllegalArgumentException("DAMAGED");
        val uuid = new UUID(in.getLong(), in.getLong());
        if (!owner.equals(uuid)) throw new IllegalArgumentException("UUID_MISMATCH");
        val phase = in.getInt();
        val level = version == 1 ? 1.0 : in.getDouble();
        val generation = version < 3 ? INITIAL_GENERATION : new UUID(in.getLong(), in.getLong());
        val type = new String(data, in.position(), data.length - header, StandardCharsets.US_ASCII);
        return new MobSnapshot(uuid, type, phase, level, generation);
    }

    private static int checksum(byte @NonNull [] bytes) {
        val crc = new CRC32();
        crc.update(bytes, 0, bytes.length - Integer.BYTES);
        return (int) crc.getValue();
    }
}

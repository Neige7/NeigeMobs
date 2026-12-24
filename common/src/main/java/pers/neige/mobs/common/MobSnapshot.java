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
    public static final int VERSION = 2;
    private static final int HEADER_V1 = Integer.BYTES * 3 + Long.BYTES * 2;
    private static final int HEADER = HEADER_V1 + Double.BYTES;
    private static final @NonNull Pattern TYPE = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    @NonNull UUID uuid;
    @NonNull String type;
    @With int phase;
    @With double level;

    public MobSnapshot(@NonNull UUID uuid, @NonNull String type, int phase) {
        this(uuid, type, phase, 1.0);
    }

    public MobSnapshot(@NonNull UUID uuid, @NonNull String type, int phase, double level) {
        if (type.length() > 128 || !TYPE.matcher(type).matches()) throw new IllegalArgumentException("INVALID_TYPE");
        if (phase < 1) throw new IllegalArgumentException("INVALID_PHASE");
        if (!Double.isFinite(level) || level <= 0 || level > Float.MAX_VALUE) throw new IllegalArgumentException("INVALID_LEVEL");
        this.uuid = uuid;
        this.type = type;
        this.phase = phase;
        this.level = level;
    }

    public byte @NonNull [] encode() {
        val name = type.getBytes(StandardCharsets.US_ASCII);
        val out = ByteBuffer.allocate(HEADER + name.length);
        out.putInt(VERSION).putLong(uuid.getMostSignificantBits()).putLong(uuid.getLeastSignificantBits());
        out.putInt(phase).putDouble(level).put(name);
        out.putInt(checksum(out.array()));
        return out.array();
    }

    public static @NonNull MobSnapshot decode(@NonNull UUID owner, byte @NonNull [] data) {
        if (data.length < Integer.BYTES) throw new IllegalArgumentException("TRUNCATED");
        val in = ByteBuffer.wrap(data);
        val version = in.getInt();
        if (version != 1 && version != VERSION) throw new IllegalArgumentException("UNSUPPORTED_VERSION " + version);
        int header = version == 1 ? HEADER_V1 : HEADER;
        if (data.length <= header || data.length > header + 128) throw new IllegalArgumentException("INVALID_SIZE");
        if (in.getInt(data.length - Integer.BYTES) != checksum(data)) throw new IllegalArgumentException("DAMAGED");
        val uuid = new UUID(in.getLong(), in.getLong());
        if (!owner.equals(uuid)) throw new IllegalArgumentException("UUID_MISMATCH");
        val phase = in.getInt();
        val level = version == 1 ? 1.0 : in.getDouble();
        val type = new String(data, in.position(), data.length - header, StandardCharsets.US_ASCII);
        return new MobSnapshot(uuid, type, phase, level);
    }

    private static int checksum(byte @NonNull [] bytes) {
        val crc = new CRC32();
        crc.update(bytes, 0, bytes.length - Integer.BYTES);
        return (int) crc.getValue();
    }
}

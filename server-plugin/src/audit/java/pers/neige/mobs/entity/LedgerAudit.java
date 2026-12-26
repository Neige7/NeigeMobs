package pers.neige.mobs.entity;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import lombok.NonNull;
import lombok.val;
import net.jpountz.lz4.LZ4BlockInputStream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import pers.neige.mobs.common.MobSnapshot;

/** 全部世界离线时核对。原库只读，复核同一批候选后也只写新的副本。 */
final class LedgerAudit {
    private static final @NonNull Pattern REGION = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private final @NonNull Set<UUID> worlds = new TreeSet<>();
    private final @NonNull Set<UUID> candidates = new TreeSet<>();
    private final @NonNull Set<UUID> saved = new HashSet<>();

    public static void main(@NonNull String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("deaths.sqlite world [world ...] [--copy=审核码]");
        val audit = new LedgerAudit();
        val source = Path.of(args[0]).toRealPath();
        val last = args[args.length - 1];
        boolean copy = last.startsWith("--copy=");
        val locks = new ArrayList<FileChannel>();
        try (val db = DriverManager.getConnection("jdbc:sqlite:" + source.toUri().toASCIIString() + "?mode=ro")) {
            val roots = new ArrayList<Path>();
            for (int i = 1; i < args.length - (copy ? 1 : 0); i++) {
                val root = Path.of(args[i]).toRealPath();
                val channel = FileChannel.open(root.resolve("session.lock"), StandardOpenOption.WRITE);
                locks.add(channel);
                if (channel.tryLock() == null) throw new IOException("世界仍在使用 " + root);
                roots.add(root);
            }
            try (val sql = db.createStatement()) {
                try (val rows = sql.executeQuery("PRAGMA user_version")) {
                    if (!rows.next() || rows.getInt(1) != 4) throw new IOException("不支持的账本版本");
                }
                try (val rows = sql.executeQuery("PRAGMA quick_check")) {
                    if (!rows.next() || !"ok".equals(rows.getString(1))) throw new IOException("账本损坏");
                }
                try (val rows = sql.executeQuery("SELECT hi,lo,claim FROM mob_lives")) {
                    while (rows.next()) {
                        if (rows.getString(3) != null) throw new IOException("存在未决死亡，请先启动插件恢复并正常停服");
                        audit.candidates.add(new UUID(rows.getLong(1), rows.getLong(2)));
                    }
                }
                for (val root : roots) audit.world(root);
                if (audit.worlds.isEmpty()) throw new IOException("无法确认世界身份");
                try (val rows = sql.executeQuery("SELECT 1 FROM ledger_worlds LIMIT 1")) {
                    if (!rows.next()) throw new IOException("缺少世界登记");
                }
                try (val rows = sql.executeQuery("SELECT world FROM ledger_worlds UNION SELECT world FROM occupants")) {
                    while (rows.next()) if (!audit.worlds.contains(UUID.fromString(rows.getString(1)))) {
                        throw new IOException("缺少已登记的世界 " + rows.getString(1));
                    }
                }
            }
            val digest = MessageDigest.getInstance("SHA-256");
            for (val id : audit.worlds) digest.update(id.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            digest.update((byte) 0);
            System.out.println("世界 " + audit.worlds.size() + "，已保存 NM " + audit.saved.size() + "，候选 " + audit.candidates.size());
            for (val id : audit.candidates) {
                System.out.println(id);
                digest.update(id.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }
            val code = "--copy=" + HexFormat.of().formatHex(digest.digest());
            if (copy) {
                if (!code.equals(last) || audit.candidates.isEmpty()) throw new IOException("审核码不匹配或没有候选");
                audit.copy(db, source);
            } else if (!audit.candidates.isEmpty()) System.out.println("确认全部世界和候选后才能生成副本 " + code);
        } finally {
            for (val channel : locks) channel.close();
        }
    }

    private void world(@NonNull Path root) throws IOException {
        scan(NbtIo.readCompressed(root.resolve("level.dat"), limit()));
        int before = worlds.size();
        val external = new HashSet<Path>();
        try (val files = Files.walk(root)) {
            val it = files.iterator();
            while (it.hasNext()) {
                val path = it.next();
                if (Files.isSymbolicLink(path)) throw new IOException("不能核对符号链接 " + path);
                if (Files.isDirectory(path)) continue;
                val name = path.getFileName().toString();
                val parent = path.getParent();
                if (name.equals("session.lock") && !parent.equals(root)) throw new IOException("嵌套世界 " + parent);
                if (path.equals(root.resolve("uid.dat"))) {
                    try (val in = new DataInputStream(Files.newInputStream(path))) {
                        identify(new UUID(in.readLong(), in.readLong()));
                    }
                } else if (path.endsWith("data/paper/metadata.dat")) {
                    val tag = NbtIo.readCompressed(path, limit());
                    identify(uuid(tag.getCompound("data").orElseThrow().getIntArray("uuid").orElseThrow()));
                } else if (parent.endsWith("entities")) {
                    val match = REGION.matcher(name);
                    if (match.matches()) region(path, Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)), external);
                    else if (!name.endsWith(".mcc")) throw new IOException("不支持的实体文件 " + path);
                    else if (!external.add(path)) external.remove(path);
                } else if (name.endsWith(".dat") && (parent.endsWith("playerdata") || parent.endsWith("players/data"))) {
                    scan(NbtIo.readCompressed(path, limit()));
                }
            }
        }
        if (worlds.size() == before || !external.isEmpty()) throw new IOException("世界身份或外置区块不完整 " + root);
    }

    private void identify(@NonNull UUID id) throws IOException {
        if (!worlds.add(id)) throw new IOException("重复世界 " + id);
    }

    private static @NonNull NbtAccounter limit() {
        return NbtAccounter.create(128L << 20);
    }

    private static @NonNull UUID uuid(int @NonNull [] value) throws IOException {
        if (value.length != 4) throw new IOException("UUID 格式错误");
        return new UUID((long) value[0] << 32 | Integer.toUnsignedLong(value[1]),
                (long) value[2] << 32 | Integer.toUnsignedLong(value[3]));
    }

    private void scan(@NonNull Tag tag) throws IOException {
        if (tag instanceof CompoundTag compound) {
            // 保守保留存档中出现的身份，也检查嵌套乘客和玩家载具。
            if (compound.contains("UUID")) retain(compound, "UUID");
            if (compound.contains("uuid")) retain(compound, "uuid");
            if (compound.contains("neigemobs:mob")) {
                val data = compound.getByteArray("neigemobs:mob").orElseThrow();
                val buf = ByteBuffer.wrap(data);
                val id = new UUID(buf.getLong(4), buf.getLong(12));
                MobSnapshot.decode(id, data);
                if (!saved.add(id)) throw new IOException("重复怪物身份 " + id);
                candidates.remove(id);
            }
            for (val child : compound.values()) scan(child);
        } else if (tag instanceof ListTag list) {
            for (val child : list) scan(child);
        }
    }

    private void retain(@NonNull CompoundTag tag, @NonNull String key) throws IOException {
        val value = tag.getIntArray(key);
        if (value.isPresent()) candidates.remove(uuid(value.get()));
    }

    private void region(@NonNull Path path, int rx, int rz, @NonNull Set<Path> external) throws IOException {
        try (val file = new RandomAccessFile(path.toFile(), "r")) {
            if (file.length() < 8192 || file.length() % 4096 != 0) throw new IOException("区域文件截断 " + path);
            val used = new BitSet();
            used.set(0, 2);
            for (int i = 0; i < 1024; i++) {
                file.seek(i * 4L);
                int entry = file.readInt();
                if (entry == 0) continue;
                int sector = entry >>> 8, count = entry & 255;
                if (count == 0 || (sector + count) * 4096L > file.length() || !used.get(sector, sector + count).isEmpty())
                    throw new IOException("无效扇区 " + path);
                used.set(sector, sector + count);
                file.seek(sector * 4096L);
                int size = file.readInt() - 1;
                int codec = file.readUnsignedByte();
                int x = rx * 32 + i % 32, z = rz * 32 + i / 32;
                boolean outside = (codec & 128) != 0;
                if (size < 0 || size > count * 4096 - 5 || outside && size != 0) throw new IOException("无效区块长度 " + path);
                val chunk = path.resolveSibling("c." + x + "." + z + ".mcc");
                if (outside && !external.add(chunk)) external.remove(chunk);
                val bytes = new byte[size];
                file.readFully(bytes);
                try (val stream = outside ? Files.newInputStream(chunk) : new ByteArrayInputStream(bytes);
                     val input = new DataInputStream(switch (codec & 127) {
                         case 1 -> new GZIPInputStream(stream);
                         case 2 -> new InflaterInputStream(stream);
                         case 3 -> stream;
                         case 4 -> new LZ4BlockInputStream(stream);
                         default -> throw new IOException("不支持的区块压缩 " + codec);
                     })) {
                    val tag = NbtIo.read(input, limit());
                    val pos = tag.getIntArray("Position").orElseThrow();
                    if (pos.length != 2 || pos[0] != x || pos[1] != z || input.read() != -1)
                        throw new IOException("区块位置或内容不匹配 " + path);
                    scan(tag.getList("Entities").orElseThrow());
                }
            }
        }
    }

    private void copy(@NonNull Connection original, @NonNull Path path) throws Exception {
        val output = path.resolveSibling("reconciled.sqlite");
        if (!Files.notExists(output)) throw new IOException("副本已存在 " + output);
        val temp = Files.createTempFile(path.getParent(), "ledger-", ".partial");
        try (val sql = original.prepareStatement("VACUUM INTO ?")) {
            sql.setString(1, temp.toString());
            sql.execute();
        }
        try (val db = DriverManager.getConnection("jdbc:sqlite:" + temp)) {
            db.setAutoCommit(false);
            try {
                for (val id : candidates) {
                    long hi = id.getMostSignificantBits(), lo = id.getLeastSignificantBits();
                    if (LedgerWriter.update(db, "DELETE FROM mob_lives WHERE hi=? AND lo=? AND claim IS NULL", hi, lo) != 1)
                        throw new SQLException("存活登记已变化");
                    LedgerWriter.update(db, "DELETE FROM occupants WHERE hi=? AND lo=?", hi, lo);
                }
                val changes = new ArrayList<SpawnLedger.Change>();
                try (val sql = db.createStatement(); val rows = sql.executeQuery("SELECT id,state FROM encounters WHERE tracking=1")) {
                    while (rows.next()) {
                        val change = Encounters.prune(rows.getString(1), rows.getString(2), candidates::contains);
                        if (change != null) changes.add(change);
                    }
                }
                for (val change : changes) change.write(db);
                db.commit();
            } catch (Exception failure) {
                db.rollback();
                throw failure;
            }
        }
        System.out.println("已生成副本 " + Files.move(temp, output));
    }
}

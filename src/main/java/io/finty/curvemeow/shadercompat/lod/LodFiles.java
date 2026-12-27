package io.finty.curvemeow.shadercompat.lod;

import io.finty.curvemeow.geometry.V;
import io.finty.curvemeow.templates.Design;
import io.finty.curvemeow.templates.Mpd;
import io.finty.curvemeow.templates.Surface;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.*;

/** One compressed, replaceable snapshot per Minecraft chunk. Only accessed by the disk worker. */
final class LodFiles {
    static final int MAX_CELLS = 8192;
    private static final int MAGIC = 0x434d4c31, MAX_RAW = 16 << 20, MAX_FILE = 4 << 20;
    private static final Pattern NAME = Pattern.compile("c\\.(-?[0-9]+)\\.(-?[0-9]+)\\.gz");
    private final Path directory;
    private final String world;
    private final long budget;
    private final Map<Column, Long> sizes = new LinkedHashMap<>();
    private long total;

    record Column(int x, int z) {
        boolean contains(V p) {
            return p.equals(p.floor())
                    && Math.floor(p.x() / 16) == x
                    && Math.floor(p.z() / 16) == z
                    && p.y() >= -2048
                    && p.y() < 2048;
        }

        int distance(int sx, int sz) {
            long dx = (x >> 1) - (long) sx, dz = (z >> 1) - (long) sz;
            if (Math.abs(dx) > LodTable.RADIUS || Math.abs(dz) > LodTable.RADIUS)
                return Integer.MAX_VALUE;
            return (int) (dx * dx + dz * dz);
        }

        String name() {
            return "c." + x + "." + z + ".gz";
        }
    }

    record Cell(
            String block, Design design, int blockLight, int skyLight, Surface.Binding surface) {
        Cell(String block, Design design, int blockLight, int skyLight) {
            this(block, design, blockLight, skyLight, null);
        }

        Cell {
            if (blockLight < 0
                    || skyLight < 0
                    || blockLight > 15
                    || skyLight > 15
                    || block.length() > 256
                    || !block.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
                throw new IllegalArgumentException("Invalid LOD cell");
        }
    }

    static String identity(String scope, String dimension, String id) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (String s : List.of(scope, dimension, id)) {
                if (s.isBlank() || s.indexOf(0) >= 0)
                    throw new IllegalArgumentException("Unidentified LOD world");
                digest.update(s.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    LodFiles(Path root, String world, long budget) throws IOException {
        if (!world.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Invalid cache identity");
        this.world = world;
        this.directory = root.resolve(world);
        this.budget = budget;
        if (!Files.isDirectory(directory)) return;
        record FileInfo(Column column, long length, long time) {}
        var found = new ArrayList<FileInfo>();
        try (var paths = Files.newDirectoryStream(directory, "c.*.gz")) {
            for (Path file : paths) {
                var m = NAME.matcher(file.getFileName().toString());
                if (!m.matches() || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                try {
                    var key =
                            new Column(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
                    if (file.getFileName().toString().equals(key.name()))
                        found.add(
                                new FileInfo(
                                        key,
                                        Files.size(file),
                                        Files.getLastModifiedTime(file).toMillis()));
                } catch (NumberFormatException | NoSuchFileException ignored) {
                }
            }
        }
        found.sort(Comparator.comparingLong(FileInfo::time));
        for (var file : found) {
            sizes.put(file.column, file.length);
            total += file.length;
        }
        trim();
    }

    List<Column> nearby(int sx, int sz) {
        return sizes.keySet().stream()
                .filter(k -> k.distance(sx, sz) != Integer.MAX_VALUE)
                .sorted(Comparator.comparingInt(k -> k.distance(sx, sz)))
                .toList();
    }

    private Mpd.Region region(Column key) {
        return new Mpd.Region(world, key.x >> 5, key.z >> 5);
    }

    void remove(Column key) throws IOException {
        Long size = sizes.remove(key);
        if (size != null) {
            total -= size;
            Files.deleteIfExists(directory.resolve(key.name()));
        }
    }

    private void trim() throws IOException {
        while (!sizes.isEmpty() && (sizes.size() > 8192 || total > budget))
            remove(sizes.keySet().iterator().next());
    }

    void replace(Column key, Map<V, Cell> cells) throws IOException {
        if (cells.isEmpty() || cells.size() > MAX_CELLS) {
            remove(key);
            return;
        }
        var entries = new TreeMap<V, Mpd.Entry>();
        for (var e : cells.entrySet()) {
            if (!key.contains(e.getKey())) throw new IOException("Wrong LOD column");
            var d = e.getValue().design;
            // Omit edit history, server revisions and group membership. Retain shared decal styles.
            entries.put(
                    e.getKey(),
                    new Mpd.Entry(
                            e.getValue().block,
                            0,
                            new Design(d.shape(), List.of(), d.decals()),
                            null,
                            e.getValue().surface()));
        }
        byte[] text = Mpd.region(region(key), entries).getBytes(StandardCharsets.UTF_8);
        if (text.length > MAX_RAW) {
            remove(key);
            return;
        }
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, "write-", ".tmp");
        try {
            try (var out =
                    new DataOutputStream(
                            new GZIPOutputStream(
                                    new BufferedOutputStream(Files.newOutputStream(temp))))) {
                out.writeInt(MAGIC);
                out.writeInt(key.x);
                out.writeInt(key.z);
                out.writeInt(entries.size());
                for (V pos : entries.keySet()) {
                    Cell cell = cells.get(pos);
                    out.writeByte((cell.skyLight << 4) | cell.blockLight);
                }
                out.writeInt(text.length);
                out.write(text);
            }
            long length = Files.size(temp);
            if (length > MAX_FILE) {
                remove(key);
                return;
            }
            Files.move(
                    temp,
                    directory.resolve(key.name()),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            Long old = sizes.remove(key);
            if (old != null) total -= old;
            sizes.put(key, length);
            total += length;
            trim();
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    Map<V, Cell> read(Column key) throws IOException {
        if (!sizes.containsKey(key)) return Map.of();
        Path file = directory.resolve(key.name());
        if (Files.size(file) > MAX_FILE) throw new IOException("Oversized LOD cache");
        try (var in =
                new DataInputStream(
                        new GZIPInputStream(
                                new BufferedInputStream(
                                        Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))))) {
            if (in.readInt() != MAGIC || in.readInt() != key.x || in.readInt() != key.z)
                throw new IOException("Wrong LOD cache header");
            int count = in.readInt();
            if (count < 1 || count > MAX_CELLS) throw new IOException("Invalid LOD cell count");
            byte[] light = new byte[count];
            in.readFully(light);
            int length = in.readInt();
            if (length < 1 || length > MAX_RAW) throw new IOException("Invalid LOD data length");
            byte[] raw = new byte[length];
            in.readFully(raw);
            if (in.read() != -1) throw new IOException("Unexpected LOD data");
            var entries =
                    new TreeMap<>(
                            Mpd.readRegion(region(key), new String(raw, StandardCharsets.UTF_8)));
            if (entries.size() != count) throw new IOException("Missing LOD data");
            var result = new LinkedHashMap<V, Cell>();
            int index = 0;
            for (var e : entries.entrySet()) {
                if (!key.contains(e.getKey())) throw new IOException("Wrong LOD position");
                int value = Byte.toUnsignedInt(light[index++]);
                result.put(
                        e.getKey(),
                        new Cell(
                                e.getValue().block(),
                                e.getValue().design(),
                                value & 15,
                                value >> 4,
                                e.getValue().surface()));
            }
            return result;
        }
    }
}

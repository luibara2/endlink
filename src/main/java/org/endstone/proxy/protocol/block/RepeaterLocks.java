package org.endstone.proxy.protocol.block;

import io.netty.buffer.ByteBuf;
import org.cloudburstmc.math.vector.Vector3i;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class RepeaterLocks {

    private static final String[] DIRECTIONS = {"south", "west", "north", "east"};
    private static final int[][] OFFSETS = {{0, 0, 1}, {-1, 0, 0}, {0, 0, -1}, {1, 0, 0}};
    private static final int MAX_TRACKED = 20_000;
    private static final Map<Integer, Diode> DIODES = diodes();

    private record Diode(boolean repeater, boolean powers, int direction, int unlockedId, int lockedId) {
    }

    private static final class Placed {
        private final Diode diode;
        private int sentId;

        private Placed(Diode diode, int sentId) {
            this.diode = diode;
            this.sentId = sentId;
        }
    }

    public record Correction(Vector3i position, int runtimeId) {
    }

    public record Found(Vector3i position, int runtimeId) {
    }

    private final Map<Vector3i, Map<Vector3i, Placed>> sections = new HashMap<>();
    private int tracked;

    public void reset() {
        sections.clear();
        tracked = 0;
    }

    public static List<List<Found>> read(ByteBuf data, int subChunkCount, int chunkX, int bottomSectionY, int chunkZ) {
        List<List<Found>> result = new ArrayList<>();
        if (data == null || subChunkCount <= 0 || !data.isReadable()) {
            return result;
        }
        ByteBuf in = data.slice();
        try {
            for (int subChunk = 0; subChunk < subChunkCount; subChunk++) {
                int version = in.readUnsignedByte();
                int storages;
                if (version == 1) {
                    storages = 1;
                } else if (version == 8 || version == 9) {
                    storages = in.readUnsignedByte();
                    if (version == 9) {
                        in.readByte();
                    }
                } else {
                    break;
                }
                if (storages > 8) {
                    break;
                }
                List<Found> found = new ArrayList<>();
                for (int layer = 0; layer < storages; layer++) {
                    int start = in.readerIndex();
                    int[] palette = SubChunkStorage.skipToPalette(in);
                    if (layer != 0 || !holdsDiode(palette)) {
                        continue;
                    }
                    SubChunkStorage blocks = SubChunkStorage.read(in.readerIndex(start));
                    for (int x = 0; x < 16; x++) {
                        for (int y = 0; y < 16; y++) {
                            for (int z = 0; z < 16; z++) {
                                int id = blocks.blockAt(SubChunkStorage.index(x, y, z));
                                if (DIODES.containsKey(id)) {
                                    found.add(new Found(Vector3i.from(chunkX * 16 + x,
                                            (bottomSectionY + subChunk) * 16 + y, chunkZ * 16 + z), id));
                                }
                            }
                        }
                    }
                }
                result.add(found);
            }
        } catch (IndexOutOfBoundsException | IllegalArgumentException malformed) {
            return result;
        }
        return result;
    }

    private static boolean holdsDiode(int[] palette) {
        for (int id : palette) {
            if (DIODES.containsKey(id)) {
                return true;
            }
        }
        return false;
    }

    public List<Correction> section(Vector3i section, List<Found> found) {
        Set<Vector3i> dirty = new LinkedHashSet<>();
        Map<Vector3i, Placed> previous = sections.remove(section);
        if (previous != null) {
            tracked -= previous.size();
            previous.keySet().forEach(position -> touch(position, dirty));
        }
        for (Found entry : found) {
            put(entry.position(), entry.runtimeId());
            touch(entry.position(), dirty);
        }
        return settle(dirty);
    }

    public List<Correction> block(Vector3i position, int runtimeId) {
        Map<Vector3i, Placed> section = sections.get(sectionOf(position));
        boolean removed = section != null && section.remove(position) != null;
        if (removed) {
            tracked--;
        }
        if (!removed && !DIODES.containsKey(runtimeId)) {
            return List.of();
        }
        put(position, runtimeId);
        Set<Vector3i> dirty = new LinkedHashSet<>();
        touch(position, dirty);
        return settle(dirty);
    }

    private void put(Vector3i position, int runtimeId) {
        Diode diode = DIODES.get(runtimeId);
        if (diode == null || tracked >= MAX_TRACKED) {
            return;
        }
        if (sections.computeIfAbsent(sectionOf(position), ignored -> new HashMap<>())
                .put(position, new Placed(diode, runtimeId)) == null) {
            tracked++;
        }
    }

    private static Vector3i sectionOf(Vector3i position) {
        return Vector3i.from(position.getX() >> 4, position.getY() >> 4, position.getZ() >> 4);
    }

    private static void touch(Vector3i position, Set<Vector3i> dirty) {
        dirty.add(position);
        for (int[] offset : OFFSETS) {
            dirty.add(position.add(offset[0], offset[1], offset[2]));
        }
    }

    private Placed at(Vector3i position) {
        Map<Vector3i, Placed> section = sections.get(sectionOf(position));
        return section == null ? null : section.get(position);
    }

    private List<Correction> settle(Set<Vector3i> positions) {
        List<Correction> corrections = new ArrayList<>();
        for (Vector3i position : positions) {
            Placed placed = at(position);
            if (placed == null || !placed.diode.repeater()) {
                continue;
            }
            boolean locked = locks(position, (placed.diode.direction() + 1) % 4)
                    || locks(position, (placed.diode.direction() + 3) % 4);
            int wanted = locked ? placed.diode.lockedId() : placed.diode.unlockedId();
            if (wanted != placed.sentId) {
                placed.sentId = wanted;
                corrections.add(new Correction(position, wanted));
            }
        }
        return corrections;
    }

    private boolean locks(Vector3i position, int side) {
        Placed neighbour = at(position.add(OFFSETS[side][0], OFFSETS[side][1], OFFSETS[side][2]));
        return neighbour != null && neighbour.diode.powers() && neighbour.diode.direction() == side;
    }

    static int repeaterId(boolean powered, String direction, int delay, boolean locked) {
        return BedrockBlockStateHash.of(powered ? "minecraft:powered_repeater" : "minecraft:unpowered_repeater", List.of(
                BlockStateValue.of("locked", BlockStateValue.Type.BOOL, locked),
                BlockStateValue.of("minecraft:cardinal_direction", BlockStateValue.Type.STRING, direction),
                BlockStateValue.of("repeater_delay", BlockStateValue.Type.INT, delay)));
    }

    static int poweredComparatorId(String direction, boolean lit, boolean subtract) {
        return BedrockBlockStateHash.of("minecraft:powered_comparator", List.of(
                BlockStateValue.of("minecraft:cardinal_direction", BlockStateValue.Type.STRING, direction),
                BlockStateValue.of("output_lit_bit", BlockStateValue.Type.BOOL, lit),
                BlockStateValue.of("output_subtract_bit", BlockStateValue.Type.BOOL, subtract)));
    }

    private static Map<Integer, Diode> diodes() {
        Map<Integer, Diode> result = new HashMap<>();
        for (int direction = 0; direction < DIRECTIONS.length; direction++) {
            for (boolean powered : new boolean[]{false, true}) {
                for (int delay = 0; delay < 4; delay++) {
                    int unlocked = repeaterId(powered, DIRECTIONS[direction], delay, false);
                    int locked = repeaterId(powered, DIRECTIONS[direction], delay, true);
                    Diode diode = new Diode(true, powered, direction, unlocked, locked);
                    result.put(unlocked, diode);
                    result.put(locked, diode);
                }
            }
            for (boolean lit : new boolean[]{false, true}) {
                for (boolean subtract : new boolean[]{false, true}) {
                    int id = poweredComparatorId(DIRECTIONS[direction], lit, subtract);
                    result.put(id, new Diode(false, true, direction, id, id));
                }
            }
        }
        return Map.copyOf(result);
    }
}

package org.endstone.proxy.palette;

import org.cloudburstmc.protocol.bedrock.data.biome.BiomeDefinitionChunkGenData;
import org.cloudburstmc.protocol.bedrock.data.biome.BiomeDefinitionData;
import org.cloudburstmc.protocol.bedrock.data.biome.BiomeDefinitions;
import org.cloudburstmc.protocol.bedrock.data.biome.BiomeReplacementData;
import org.cloudburstmc.protocol.bedrock.packet.BiomeDefinitionListPacket;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ClientBiomeIds {
    static final int FIRST_CUSTOM_ID = 30000;
    private static final int LAST_CUSTOM_ID = Short.MAX_VALUE;

    private final Map<String, Integer> idsByName = new HashMap<>();
    private final Set<Integer> usedIds = new HashSet<>();

    public synchronized Map<Integer, Integer> apply(String backendName, BiomeDefinitionListPacket packet) {
        if (packet.getBiomes() == null) {
            return Map.of();
        }
        Map<String, BiomeDefinitionData> definitions = packet.getBiomes().getDefinitions();
        Map<String, Integer> custom = new LinkedHashMap<>();
        definitions.forEach((name, definition) -> {
            if (definition.getId() != null && (definition.getId() & 0xffff) >= FIRST_CUSTOM_ID) {
                custom.put(name, definition.getId() & 0xffff);
            }
        });
        if (custom.isEmpty()) {
            return Map.of();
        }

        List<String> clashing = new ArrayList<>();
        custom.forEach((name, id) -> {
            if (!idsByName.containsKey(name)) {
                if (usedIds.add(id)) {
                    idsByName.put(name, id);
                } else {
                    clashing.add(name);
                }
            }
        });
        int next = FIRST_CUSTOM_ID;
        for (String name : clashing) {
            while (next <= LAST_CUSTOM_ID && usedIds.contains(next)) {
                next++;
            }
            if (next > LAST_CUSTOM_ID) {
                System.out.printf(
                        "WARNING: no free biome id is left for %s from backend %s; the player's client may refuse it.%n",
                        name, backendName
                );
                break;
            }
            usedIds.add(next);
            idsByName.put(name, next);
        }

        Map<Integer, Integer> moved = new HashMap<>();
        custom.forEach((name, id) -> {
            Integer clientId = idsByName.get(name);
            if (clientId != null && !clientId.equals(id)) {
                moved.put(id, clientId);
            }
        });
        if (moved.isEmpty()) {
            return Map.of();
        }

        Map<String, BiomeDefinitionData> rewritten = new LinkedHashMap<>();
        definitions.forEach((name, definition) -> rewritten.put(name, withIds(definition, moved)));
        packet.setBiomes(new BiomeDefinitions(rewritten));
        return Map.copyOf(moved);
    }

    private static BiomeDefinitionData withIds(BiomeDefinitionData source, Map<Integer, Integer> moved) {
        Integer id = source.getId() == null ? null : moved.getOrDefault(source.getId() & 0xffff, source.getId());
        return new BiomeDefinitionData(
                id,
                source.getTemperature(),
                source.getDownfall(),
                source.getRedSporeDensity(),
                source.getBlueSporeDensity(),
                source.getAshDensity(),
                source.getWhiteAshDensity(),
                source.getFoliageSnow(),
                source.getDepth(),
                source.getScale(),
                source.getMapWaterColor(),
                source.isRain(),
                source.getTags(),
                withIds(source.getChunkGenData(), moved)
        );
    }

    private static BiomeDefinitionChunkGenData withIds(BiomeDefinitionChunkGenData source, Map<Integer, Integer> moved) {
        if (source == null || source.getBiomeReplacements() == null) {
            return source;
        }
        List<BiomeReplacementData> replacements = new ArrayList<>();
        for (BiomeReplacementData replacement : source.getBiomeReplacements()) {
            List<Short> targets = new ArrayList<>();
            for (Short target : replacement.getTargetBiomes()) {
                targets.add((short) (int) moved.getOrDefault(target & 0xffff, (int) target));
            }
            replacements.add(new BiomeReplacementData(
                    moved.getOrDefault(replacement.getBiome(), replacement.getBiome()),
                    replacement.getDimension(),
                    targets,
                    replacement.getAmount(),
                    replacement.getNoiseFrequencyScale(),
                    replacement.getReplacementIndex()
            ));
        }
        return new BiomeDefinitionChunkGenData(
                source.getClimate(),
                source.getConsolidatedFeatures(),
                source.getMountainParams(),
                source.getSurfaceMaterialAdjustment(),
                source.getSurfaceMaterial(),
                source.isHasDefaultOverworldSurface(),
                source.isHasSwampSurface(),
                source.isHasFrozenOceanSurface(),
                source.isHasTheEndSurface(),
                source.getMesaSurface(),
                source.getCappedSurface(),
                source.getOverworldGenRules(),
                source.getMultinoiseGenRules(),
                source.getLegacyWorldGenRules(),
                replacements,
                source.getVillageType(),
                source.getSurfaceBuilderData(),
                source.getSubsurfaceBuilderData()
        );
    }
}

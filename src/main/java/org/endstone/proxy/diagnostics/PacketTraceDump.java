package org.endstone.proxy.diagnostics;

import io.netty.channel.Channel;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.BedrockPacketCodec;
import org.cloudburstmc.protocol.bedrock.netty.codec.packet.PacketTrace;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

public final class PacketTraceDump {
    private static final Path DIR = Path.of(System.getProperty("proxy.traceDir", "logs/packet-trace"));
    private static final int KEEP = Integer.getInteger("proxy.traceKeepFiles", 400);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "packet-trace-writer");
        t.setDaemon(true);
        return t;
    });

    private PacketTraceDump() {
    }

    public static void dump(Channel channel, String player, String header) {
        if (PacketTrace.SIZE <= 0 || channel == null) {
            return;
        }
        BedrockPacketCodec codec;
        try {
            codec = channel.pipeline().get(BedrockPacketCodec.class);
        } catch (Throwable t) {
            return;
        }
        if (codec == null || codec.trace() == null) {
            return;
        }
        List<String> lines = new ArrayList<>();
        lines.add(header);
        lines.addAll(codec.trace().lines());
        String safe = player == null ? "unknown" : player.replaceAll("[^A-Za-z0-9_-]", "_");
        Path file = DIR.resolve(LocalDateTime.now().format(STAMP) + "-" + safe + ".txt");
        WRITER.execute(() -> write(file, lines));
    }

    private static void write(Path file, List<String> lines) {
        try {
            Files.createDirectories(DIR);
            Files.write(file, lines, StandardCharsets.UTF_8);
            try (Stream<Path> files = Files.list(DIR)) {
                List<Path> all = files.sorted(Comparator.comparing(Path::getFileName).reversed()).toList();
                for (int i = KEEP; i < all.size(); i++) {
                    Files.deleteIfExists(all.get(i));
                }
            }
        } catch (IOException e) {
            System.out.println("Could not write packet trace " + file + ": " + e);
        }
    }
}

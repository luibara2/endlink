package org.cloudburstmc.protocol.bedrock.netty.codec.packet;

import java.util.ArrayList;
import java.util.List;

public final class PacketTrace {
    public static final int SIZE = Integer.getInteger("bedrock.traceSize", 0);
    public static final int DETAIL_BYTES = Integer.getInteger("bedrock.traceDetailBytes", 512);
    private static final int DETAIL_CHARS = 400;

    private final long[] at;
    private final char[] direction;
    private final String[] name;
    private final int[] bytes;
    private final String[] detail;
    private int next;
    private long total;
    private long totalBytesOut;
    private long totalBytesIn;

    PacketTrace(int size) {
        this.at = new long[size];
        this.direction = new char[size];
        this.name = new String[size];
        this.bytes = new int[size];
        this.detail = new String[size];
    }

    synchronized void add(char direction, String name, int bytes, Object packet) {
        int i = this.next;
        this.at[i] = System.currentTimeMillis();
        this.direction[i] = direction;
        this.name[i] = name;
        this.bytes[i] = bytes;
        this.detail[i] = packet != null && bytes <= DETAIL_BYTES ? describe(packet) : null;
        this.next = (i + 1) % this.at.length;
        this.total++;
        if (direction == '>') {
            this.totalBytesOut += bytes;
        } else {
            this.totalBytesIn += bytes;
        }
    }

    private static String describe(Object packet) {
        try {
            String text = String.valueOf(packet).replace('\n', ' ').replace('\r', ' ');
            return text.length() > DETAIL_CHARS ? text.substring(0, DETAIL_CHARS) + "..." : text;
        } catch (Throwable t) {
            return "(toString failed: " + t + ")";
        }
    }

    public synchronized List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add("packets traced " + this.total + ", bytes out " + this.totalBytesOut + ", bytes in " + this.totalBytesIn
                + " (> sent to the remote, < received from it)");
        int size = this.at.length;
        int count = (int) Math.min(this.total, size);
        long last = count == 0 ? 0 : this.at[(this.next - 1 + size) % size];
        for (int k = count; k > 0; k--) {
            int i = (this.next - k + size) % size;
            StringBuilder line = new StringBuilder();
            line.append(String.format("%8.3fs %c %-42s %8d", (this.at[i] - last) / 1000.0, this.direction[i], this.name[i], this.bytes[i]));
            if (this.detail[i] != null) {
                line.append("  ").append(this.detail[i]);
            }
            out.add(line.toString());
        }
        return out;
    }
}

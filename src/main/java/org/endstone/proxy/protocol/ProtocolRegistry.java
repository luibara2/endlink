package org.endstone.proxy.protocol;

import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.packet.PlayStatusPacket;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Maps a connecting client protocol to a backend protocol, chaining adjacent-version translators when
 * the two are several versions apart &mdash; the ViaVersion / endweave model.
 *
 * <p>Translators are stored as a <em>directed</em> graph: every edge goes from a newer protocol to an
 * older one (the only direction the proxy needs, since clients are newer than or equal to backends).
 * {@link #findBinding(int, int)} runs a BFS for the shortest chain of edges from the client protocol
 * down to the backend protocol. A single-hop result returns the raw translator; a multi-hop result is
 * wrapped in a {@link ChainedPacketTranslator}. Equal protocols use {@link IdentityTranslator898}.</p>
 *
 * @see ChainedPacketTranslator
 * @see org.endstone.proxy.protocol.ProtocolBinding
 */
public final class ProtocolRegistry {
    private final Map<Integer, BedrockCodec> codecs;
    private final Map<Integer, List<Edge>> outgoing;
    private final Map<Long, Optional<List<PacketTranslator>>> pathCache = new ConcurrentHashMap<>();

    private record Edge(int target, PacketTranslator translator) {
    }

    private ProtocolRegistry(Map<Integer, BedrockCodec> codecs, Map<Integer, List<Edge>> outgoing) {
        this.codecs = Map.copyOf(codecs);
        Map<Integer, List<Edge>> copy = new LinkedHashMap<>();
        for (Map.Entry<Integer, List<Edge>> entry : outgoing.entrySet()) {
            copy.put(entry.getKey(), new ArrayList<>(entry.getValue()));
        }
        // Mutable on purpose: addons register upgrade edges at runtime (hot load/reload), and the
        // graph has to accept them. Every mutation clears pathCache, so a new edge is seen at once.
        this.outgoing = copy;
    }

    public static ProtocolRegistry createDefault() {
        return defaultBuilder().build();
    }

    /**
     * Everything {@link #createDefault()} registers, still open for more.
     *
     * <p>Exists so an addon can contribute edges the proxy has no business knowing about. The proxy's
     * own graph ordinarily goes newer&rarr;older only; an addon adds the upgrade edge its translator needs, and a proxy running without it has no idea that direction exists.</p>
     *
     * <p>2169&rarr;2193 is the single exception the proxy owns, added because a backend that updates
     * before its players leaves them with no path at all. It is justified by being one known version
     * step whose translation inverts exactly, not by a general willingness to route upwards; see
     * {@link LegacyClientTo2192Translator}.</p>
     */
    public static Builder defaultBuilder() {
        return builder()
                // All known client/backend codecs.
                .codec(CanonicalProtocol.V1_21_130)
                .codec(CanonicalProtocol.V1_26_0)
                .codec(CanonicalProtocol.V1_26_10)
                .codec(CanonicalProtocol.V1_26_20)
                .codec(CanonicalProtocol.V1_26_30)
                .codec(CanonicalProtocol.V1_26_40)
                .codec(CanonicalProtocol.V1_26_45)
                .codec(CanonicalProtocol.V1_26_50)
                .codec(CanonicalProtocol.V1_26_60)
                .codec(CanonicalProtocol.V1_26_70)
                // Directed adjacent translators (newer -> older). Longer gaps are auto-chained.
                .edge(CanonicalProtocol.V1_26_70, CanonicalProtocol.V1_26_60, ModernClientTo2225Translator.INSTANCE)
                // 2225 -> 2193 is the 1.26.60 step: seven packets reshaped, eight added, and six
                // vanilla blocks given new properties. See ModernClientTo2193Translator.
                .edge(CanonicalProtocol.V1_26_60, CanonicalProtocol.V1_26_50, ModernClientTo2193Translator.INSTANCE)
                // 2193 -> 2169 is a real format step, not the renumbering the one below it is: the
                // codecs reshape thirteen packets across it and the pairing is isCrossProtocol().
                // It still rewrites nothing itself, because each leg's codec writes its own shape --
                // see ModernClientTo2169Translator for why that is enough here and what would have
                // to change if it stopped being.
                .edge(CanonicalProtocol.V1_26_50, CanonicalProtocol.V1_26_45, ModernClientTo2169Translator.INSTANCE)
                // The one upgrade edge this proxy owns, and the exception to the newer->older rule
                // above. It is the edge on the line before, reversed, and it is here because the days
                // after a release need it as badly as the days before: once the backends are on
                // 1.26.50, a player who has not updated has no path through this graph at all and is
                // refused outright. The step is symmetric -- the codecs reshape both ways and the
                // block table inverts -- so the only thing the reverse needs of its own is a drop
                // rule for the two packets 1.26.50 added. Registered through upgradeEdge, which
                // already existed for addons, so edge()'s direction check stays as loud as it was.
                // See LegacyClientTo2192Translator.
                .upgradeEdge(CanonicalProtocol.V1_26_45, CanonicalProtocol.V1_26_50, LegacyClientTo2192Translator.INSTANCE)
                // 2169 -> 2168 carries no packet rewriting. The only difference between the two is
                // the RemoveScore constant, and that is settled per-leg by each codec's own helper
                // when it encodes: a packet decoded from a 2169 client is a plain POJO by the time
                // the 2168 backend codec writes it. An identity edge is the whole translation, and
                // it is what lets a 1.26.45 client reach the 1.26.44 backends Endstone still builds
                // against.
                .edge(CanonicalProtocol.V1_26_45, CanonicalProtocol.V1_26_40, IdentityTranslator898.INSTANCE)
                .edge(CanonicalProtocol.V1_26_40, CanonicalProtocol.V1_26_30, ModernClientTo1001Translator.INSTANCE)
                .edge(CanonicalProtocol.V1_26_30, CanonicalProtocol.V1_26_20, ModernClientTo975Translator.INSTANCE)
                .edge(CanonicalProtocol.V1_26_20, CanonicalProtocol.V1_26_10, ModernClientTo944Translator.INSTANCE)
                .edge(CanonicalProtocol.V1_26_20, CanonicalProtocol.V1_21_130, ModernClientTo898Translator.INSTANCE)
                .edge(CanonicalProtocol.V1_26_10, CanonicalProtocol.V1_21_130, ModernClientTo898Translator.INSTANCE)
                .edge(CanonicalProtocol.V1_26_0, CanonicalProtocol.V1_21_130, ModernClientTo898Translator.INSTANCE);
    }

    public static Builder builder() {
        return new Builder();
    }

    public Optional<BedrockCodec> findClientCodec(int protocolVersion) {
        return Optional.ofNullable(codecs.get(protocolVersion));
    }

    public Optional<BedrockCodec> findBackendCodec(int protocolVersion) {
        return Optional.ofNullable(codecs.get(protocolVersion));
    }

    public Optional<ProtocolBinding> findClient(int protocolVersion) {
        return findClientCodec(protocolVersion).map(clientCodec -> new ProtocolBinding(
                clientCodec,
                clientCodec,
                clientCodec,
                IdentityTranslator898.INSTANCE
        ));
    }

    public Optional<ProtocolBinding> findBinding(int clientProtocolVersion, int backendProtocolVersion) {
        BedrockCodec clientCodec = codecs.get(clientProtocolVersion);
        BedrockCodec backendCodec = codecs.get(backendProtocolVersion);
        if (clientCodec == null || backendCodec == null) {
            return Optional.empty();
        }
        if (clientProtocolVersion == backendProtocolVersion) {
            return Optional.of(new ProtocolBinding(clientCodec, backendCodec, backendCodec, IdentityTranslator898.INSTANCE));
        }
        return findPath(clientProtocolVersion, backendProtocolVersion).map(path -> {
            PacketTranslator translator = path.size() == 1
                    ? path.get(0)
                    : new ChainedPacketTranslator(path, true);
            return new ProtocolBinding(clientCodec, backendCodec, backendCodec, translator);
        });
    }

    /**
     * Shortest directed chain of translators from {@code clientProtocol} down to {@code backendProtocol},
     * ordered client &rarr; backend. Empty Optional when no path exists.
     */
    public synchronized Optional<List<PacketTranslator>> findPath(int clientProtocol, int backendProtocol) {
        if (clientProtocol == backendProtocol) {
            return Optional.of(List.of());
        }
        long key = (((long) clientProtocol) << 32) | (backendProtocol & 0xffffffffL);
        return pathCache.computeIfAbsent(key, ignored -> bfs(clientProtocol, backendProtocol));
    }

    /**
     * Adds one directed edge at runtime, for an addon hot-loaded or reloaded after startup. The
     * path cache is cleared, so the next lookup sees the edge; sessions already bound keep the
     * translator they were bound with, because their classes stay loaded after their classloader
     * closes.
     */
    public synchronized void addEdge(int from, int to, PacketTranslator translator) {
        outgoing.computeIfAbsent(from, ignored -> new ArrayList<>()).add(new Edge(to, translator));
        pathCache.clear();
    }

    /**
     * Removes one specific edge at runtime, when the addon that registered it is unloaded. Matched
     * by translator identity, not classloader: an addon may register a shared translator, and only
     * the exact registration it made is its to remove.
     */
    public synchronized void removeEdge(int from, int to, PacketTranslator translator) {
        List<Edge> edges = outgoing.get(from);
        if (edges == null) {
            return;
        }
        boolean removed = edges.removeIf(edge -> edge.target() == to && edge.translator() == translator);
        if (edges.isEmpty()) {
            outgoing.remove(from);
        }
        if (removed) {
            pathCache.clear();
        }
    }

    private Optional<List<PacketTranslator>> bfs(int clientProtocol, int backendProtocol) {
        Map<Integer, Integer> parent = new LinkedHashMap<>();
        Map<Integer, PacketTranslator> parentEdge = new LinkedHashMap<>();
        Deque<Integer> queue = new ArrayDeque<>();
        queue.add(clientProtocol);
        parent.put(clientProtocol, clientProtocol);

        while (!queue.isEmpty()) {
            int current = queue.poll();
            if (current == backendProtocol) {
                return Optional.of(reconstruct(clientProtocol, backendProtocol, parent, parentEdge));
            }
            for (Edge edge : outgoing.getOrDefault(current, List.of())) {
                if (!parent.containsKey(edge.target())) {
                    parent.put(edge.target(), current);
                    parentEdge.put(edge.target(), edge.translator());
                    queue.add(edge.target());
                }
            }
        }
        return Optional.empty();
    }

    private static List<PacketTranslator> reconstruct(int from, int to, Map<Integer, Integer> parent,
                                                      Map<Integer, PacketTranslator> parentEdge) {
        List<PacketTranslator> reversed = new ArrayList<>();
        int node = to;
        while (node != from) {
            reversed.add(parentEdge.get(node));
            node = parent.get(node);
        }
        Collections.reverse(reversed);
        return List.copyOf(reversed);
    }

    public Collection<ProtocolBinding> supportedClients() {
        return Collections.unmodifiableCollection(codecs.values().stream()
                .map(codec -> new ProtocolBinding(codec, codec, codec, IdentityTranslator898.INSTANCE))
                .toList());
    }

    public BedrockCodec advertisedClientCodec() {
        return codecs.values().stream()
                .max((left, right) -> Integer.compare(left.getProtocolVersion(), right.getProtocolVersion()))
                .orElse(CanonicalProtocol.V1_21_130.codec());
    }

    public PlayStatusPacket.Status unsupportedStatus(int protocolVersion) {
        int newestSupportedProtocol = advertisedClientCodec().getProtocolVersion();
        return protocolVersion > newestSupportedProtocol
                ? PlayStatusPacket.Status.LOGIN_FAILED_SERVER_OLD
                : PlayStatusPacket.Status.LOGIN_FAILED_CLIENT_OLD;
    }

    public static final class Builder {
        private final Map<Integer, BedrockCodec> codecs = new LinkedHashMap<>();
        private final Map<Integer, List<Edge>> outgoing = new LinkedHashMap<>();

        private Builder() {
        }

        public Builder codec(CanonicalProtocol protocol) {
            BedrockCodec codec = protocol.codec();
            codecs.putIfAbsent(codec.getProtocolVersion(), codec);
            return this;
        }

        /**
         * Registers a directed adjacent translator from a newer protocol to an older one.
         */
        public Builder edge(CanonicalProtocol newer, CanonicalProtocol older, PacketTranslator translator) {
            if (translator == null) {
                throw new IllegalArgumentException("translator cannot be null");
            }
            int from = newer.protocolVersion();
            int to = older.protocolVersion();
            if (from <= to) {
                throw new IllegalArgumentException("edge must go from a newer protocol to an older one: " + from + " -> " + to);
            }
            codec(newer);
            codec(older);
            outgoing.computeIfAbsent(from, ignored -> new ArrayList<>()).add(new Edge(to, translator));
            return this;
        }

        /**
         * Registers a directed adjacent translator from an older protocol to a newer one.
         *
         * <p>The mirror image of {@link #edge(CanonicalProtocol, CanonicalProtocol, PacketTranslator)},
         * and the only way an older client can reach a newer backend. Kept as a separate method rather
         * than relaxing {@code edge}'s direction check, so that registering a downgrade backwards stays
         * the loud mistake it is today.</p>
         */
        public Builder upgradeEdge(CanonicalProtocol older, CanonicalProtocol newer, PacketTranslator translator) {
            if (translator == null) {
                throw new IllegalArgumentException("translator cannot be null");
            }
            int from = older.protocolVersion();
            int to = newer.protocolVersion();
            if (from >= to) {
                throw new IllegalArgumentException("upgrade edge must go from an older protocol to a newer one: " + from + " -> " + to);
            }
            codec(older);
            codec(newer);
            outgoing.computeIfAbsent(from, ignored -> new ArrayList<>()).add(new Edge(to, translator));
            return this;
        }

        public ProtocolRegistry build() {
            return new ProtocolRegistry(codecs, outgoing);
        }
    }
}

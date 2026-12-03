package ru.minemod.rapbattle;

import java.util.UUID;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import ru.minemod.rapbattle.client.BattleClient;

public final class BattleNetwork {
    public static final int MAX_VERSE = 384;
    private static final String VERSION = "12";
    static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        ResourceLocation.fromNamespaceAndPath(RapBattle.ID, "duel"), () -> VERSION, BattleNetwork::compatible, BattleNetwork::compatible);

    static boolean compatible(String remote) {
        return VERSION.equals(remote) || NetworkRegistry.ABSENT.version().equals(remote)
            || NetworkRegistry.ACCEPTVANILLA.equals(remote);
    }

    public static boolean present(net.minecraft.network.Connection connection) {
        return connection != null && (connection.isMemoryConnection() || CHANNEL.isRemotePresent(connection));
    }

    public record State(UUID battleId, String phase, int mobEntityId, String mobName,
                        int tier, int wins, List<String> prompts, List<String> mobVerses, List<List<String>> playerRhymes, String reason,
                        String judgeName, String quote, String roast, int cold, boolean llm,
                        int goal, String track, int bpm, boolean freestyle, String boss, String mobType) {
        private void write(FriendlyByteBuf buf) {
            buf.writeUUID(battleId);
            buf.writeUtf(phase, 12);
            buf.writeVarInt(mobEntityId);
            buf.writeUtf(mobName, 128);
            buf.writeByte(tier);
            buf.writeVarInt(wins);
            buf.writeByte(prompts.size());
            for (int i = 0; i < prompts.size(); i++) {
                buf.writeUtf(prompts.get(i), 64);
                buf.writeUtf(mobVerses.get(i), MAX_VERSE);
                for (String cue : playerRhymes.get(i)) buf.writeUtf(cue, 32);
            }
            buf.writeUtf(reason, 1024);
            buf.writeUtf(judgeName, 128);
            buf.writeUtf(quote, 160);
            buf.writeUtf(roast, 256);
            buf.writeByte(cold);
            buf.writeBoolean(llm);
            buf.writeByte(goal);
            buf.writeUtf(track, 48);
            buf.writeVarInt(bpm);
            buf.writeBoolean(freestyle);
            buf.writeUtf(boss, 32);
            buf.writeUtf(mobType, 128);
        }

        private static State read(FriendlyByteBuf buf) {
            UUID id = buf.readUUID();
            String phase = buf.readUtf(12);
            int entity = buf.readVarInt();
            String name = buf.readUtf(128);
            int tier = buf.readUnsignedByte();
            int wins = buf.readVarInt();
            int rounds = readCount(buf);
            var prompts = new java.util.ArrayList<String>(rounds);
            var verses = new java.util.ArrayList<String>(rounds);
            var cues = new java.util.ArrayList<List<String>>(rounds);
            for (int i = 0; i < rounds; i++) {
                prompts.add(buf.readUtf(64));
                verses.add(buf.readUtf(MAX_VERSE));
                cues.add(List.of(buf.readUtf(32), buf.readUtf(32), buf.readUtf(32), buf.readUtf(32)));
            }
            return new State(id, phase, entity, name, tier, wins, List.copyOf(prompts), List.copyOf(verses), List.copyOf(cues),
                buf.readUtf(1024), buf.readUtf(128), buf.readUtf(160), buf.readUtf(256), buf.readByte(), buf.readBoolean(),
                buf.readUnsignedByte(), buf.readUtf(48), buf.readVarInt(), buf.readBoolean(), buf.readUtf(32), buf.readUtf(128));
        }
    }

    public record Take(String transcript, int voice, int rhythm, int rhymeHits, int accents) {
        public Take(String transcript, int voice, int rhythm, int rhymeHits) { this(transcript, voice, rhythm, rhymeHits, 0); }
        public Take(String transcript, int voice, int rhythm) {
            this(transcript, voice, rhythm, 0);
        }
    }

    private static int readCount(FriendlyByteBuf buf) {
        int count = buf.readUnsignedByte();
        if (count < 1 || count > BattleTimeline.MAX_ROUNDS) throw new IllegalArgumentException("Invalid round count");
        return count;
    }

    private record Submission(UUID battleId, List<Take> takes) {
        private void write(FriendlyByteBuf buf) {
            buf.writeUUID(battleId);
            if (takes.isEmpty() || takes.size() > BattleTimeline.MAX_ROUNDS) throw new IllegalArgumentException("Invalid round count");
            buf.writeByte(takes.size());
            for (Take take : takes) {
                buf.writeUtf(take.transcript(), MAX_VERSE);
                buf.writeByte(take.voice());
                buf.writeByte(take.rhythm());
                buf.writeByte(take.rhymeHits());
                buf.writeShort(take.accents());
            }
        }

        private static Submission read(FriendlyByteBuf buf) {
            UUID id = buf.readUUID();
            int count = readCount(buf);
            var takes = new java.util.ArrayList<Take>(count);
            for (int i = 0; i < count; i++) {
                takes.add(new Take(buf.readUtf(MAX_VERSE), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readUnsignedShort()));
            }
            return new Submission(id, List.copyOf(takes));
        }
    }

    private record Leave(UUID battleId) {}
    private record ResetMastery() {}
    public record Thought(ResourceLocation dimension, int entity, double x, double y, double z, String text) {}
    private record Freeze(ResourceLocation dimension, boolean frozen) {}

    static void register() {
        Comebacks.register();
        CHANNEL.messageBuilder(State.class, 0, NetworkDirection.PLAY_TO_CLIENT)
            .encoder(State::write).decoder(State::read)
            .consumerMainThread((msg, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> BattleClient.show(msg))).add();
        CHANNEL.messageBuilder(Submission.class, 1, NetworkDirection.PLAY_TO_SERVER)
            .encoder(Submission::write).decoder(Submission::read)
            .consumerMainThread((msg, ctx) -> BattleManager.submit(ctx.get().getSender(),
                msg.battleId(), msg.takes())).add();
        CHANNEL.messageBuilder(Leave.class, 2, NetworkDirection.PLAY_TO_SERVER)
            .encoder((msg, buf) -> buf.writeUUID(msg.battleId())).decoder(buf -> new Leave(buf.readUUID()))
            .consumerMainThread((msg, ctx) -> BattleManager.leave(ctx.get().getSender(), msg.battleId())).add();
        CHANNEL.messageBuilder(Thought.class, 3, NetworkDirection.PLAY_TO_CLIENT)
            .encoder((msg, buf) -> {
                buf.writeResourceLocation(msg.dimension());
                buf.writeVarInt(msg.entity());
                buf.writeDouble(msg.x());
                buf.writeDouble(msg.y());
                buf.writeDouble(msg.z());
                buf.writeUtf(msg.text(), 160);
            })
            .decoder(buf -> new Thought(buf.readResourceLocation(), buf.readVarInt(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readUtf(160)))
            .consumerMainThread((msg, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> BattleClient.thought(msg))).add();
        CHANNEL.messageBuilder(Freeze.class, 4, NetworkDirection.PLAY_TO_CLIENT)
            .encoder((msg, buf) -> {
                buf.writeResourceLocation(msg.dimension());
                buf.writeBoolean(msg.frozen());
            })
            .decoder(buf -> new Freeze(buf.readResourceLocation(), buf.readBoolean()))
            .consumerMainThread((msg, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> BattleClient.freeze(msg.dimension(), msg.frozen()))).add();
        CHANNEL.messageBuilder(Preferences.class, 5, NetworkDirection.PLAY_TO_SERVER)
            .encoder((msg, buf) -> {
                buf.writeBoolean(msg.freestyle());
                buf.writeBoolean(msg.comebacks());
                buf.writeUtf(msg.easy(), 48);
                buf.writeUtf(msg.medium(), 48);
                buf.writeUtf(msg.hard(), 48);
            })
            .decoder(buf -> new Preferences(buf.readBoolean(), buf.readBoolean(), buf.readUtf(48), buf.readUtf(48), buf.readUtf(48)))
            .consumerMainThread((msg, ctx) -> BattleManager.preferences(ctx.get().getSender(), msg)).add();
        CHANNEL.messageBuilder(ResetMastery.class, 6, NetworkDirection.PLAY_TO_SERVER)
            .encoder((msg, buf) -> {}).decoder(buf -> new ResetMastery())
            .consumerMainThread((msg, ctx) -> BattleManager.resetMastery(ctx.get().getSender())).add();
    }

    static void send(ServerPlayer player, State state) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), state);
    }

    static void freeze(ServerLevel level, boolean frozen) {
        for (ServerPlayer player : level.players()) freeze(player, frozen);
    }

    static void freeze(ServerPlayer player, boolean frozen) {
        if (!present(player.connection.connection)) return;
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Freeze(player.level().dimension().location(), frozen));
    }

    static void thought(Mob mob, String text) {
        var thought = new Thought(mob.level().dimension().location(), mob.getId(), mob.getX(), mob.getY(1) + .25, mob.getZ(), text);
        for (var player : ((ServerLevel) mob.level()).players())
            if (player.distanceToSqr(mob) < 28 * 28 && present(player.connection.connection))
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), thought);
    }

    static void thought(ServerPlayer listener, Mob mob, String text) {
        if (present(listener.connection.connection))
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> listener), new Thought(mob.level().dimension().location(), mob.getId(),
                mob.getX(), mob.getY(1) + .25, mob.getZ(), text.substring(0, Math.min(160, text.length()))));
    }

    public static void submit(UUID battleId, List<Take> takes) {
        CHANNEL.sendToServer(new Submission(battleId, List.copyOf(takes)));
    }

    public static void leave(UUID battleId) {
        CHANNEL.sendToServer(new Leave(battleId));
    }

    public static void resetMastery() { CHANNEL.sendToServer(new ResetMastery()); }

    record Preferences(boolean freestyle, boolean comebacks, String easy, String medium, String hard) {
        String track(int tier) { return switch (tier) { case 1 -> easy; case 2 -> medium; default -> hard; }; }
    }

    public static void preferences(RapSettings.BattleOptions options) {
        CHANNEL.sendToServer(new Preferences(options.freestyle(), options.comebacks(), options.easy(), options.medium(), options.hard()));
    }
}

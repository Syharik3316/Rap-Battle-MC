package ru.minemod.rapbattle;

import com.google.gson.Gson;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.PacketDistributor;

import ru.minemod.rapbattle.client.OnlineClient;

import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

public final class OnlineNetwork {
    private static final Gson JSON = new Gson();
    public static final UUID NONE = new UUID(0, 0);

    public enum Phase {
        INVITE,
        LOBBY,
        LIVE,
        JUDGING,
        FINISHED,
        CLOSED
    }

    public enum Op {
        ACCEPT,
        LEAVE,
        SETTINGS,
        READY
    }

    public record Options(int tier, int rounds, String track, boolean free, boolean guestFirst) {
        public boolean valid() {
            return tier >= 1
                    && tier <= 3
                    && rounds >= 1
                    && rounds <= 5
                    && track != null
                    && (track.isEmpty()
                            || BattleTimeline.tracks(tier).stream()
                                    .anyMatch(t -> t.id().equals(track)));
        }

        public int speaker(int turn) {
            return (turn + (guestFirst ? 1 : 0)) % 2;
        }
    }

    public record View(
            UUID id,
            Phase phase,
            String host,
            String guest,
            int seat,
            Options options,
            int revision,
            int ready,
            int bpm,
            int delay,
            int maxRounds,
            List<String> cues,
            int winner,
            String message) {
        public String name(int side) {
            return side == 0 ? host : guest;
        }
    }

    public record Action(UUID id, Op op, int revision, Options options) {}

    public record Sound(UUID id, int turn, int offset, byte[] pcm) {
        void write(FriendlyByteBuf b) {
            b.writeUUID(id);
            b.writeByte(turn);
            b.writeVarInt(offset);
            b.writeByteArray(pcm);
        }

        static Sound read(FriendlyByteBuf b) {
            return new Sound(
                    b.readUUID(), b.readUnsignedByte(), b.readVarInt(), b.readByteArray(640));
        }
    }

    private record StageAudio(Sound sound) {}

    public record Words(UUID id, int turn, String text) {}

    public record Download(UUID id, int size, int offset, byte[] data) {}

    public record AdminProfile(JudgeProfile profile) {}

    public record AdminEdit(JudgeProfile profile, String key, boolean test) {}

    public record Notice(String text) {}

    public record Saved(UUID id) {}

    private static <T> void up(
            int id,
            Class<T> type,
            BiConsumer<T, FriendlyByteBuf> encode,
            Function<FriendlyByteBuf, T> decode,
            BiConsumer<ServerPlayer, T> handle) {
        BattleNetwork.CHANNEL
                .messageBuilder(type, id, NetworkDirection.PLAY_TO_SERVER)
                .encoder(encode)
                .decoder(decode)
                .consumerMainThread(
                        (msg, ctx) -> {
                            var player = ctx.get().getSender();
                            if (player != null && RapBattle.online(player.server))
                                handle.accept(player, msg);
                        })
                .add();
    }

    static void register() {
        var c = BattleNetwork.CHANNEL;
        up(
                7,
                Action.class,
                (m, b) -> {
                    b.writeUUID(m.id());
                    b.writeEnum(m.op());
                    b.writeVarInt(m.revision());
                    b.writeUtf(JSON.toJson(m.options()), 256);
                },
                b ->
                        new Action(
                                b.readUUID(),
                                b.readEnum(Op.class),
                                b.readVarInt(),
                                JSON.fromJson(b.readUtf(256), Options.class)),
                OnlineDuels::action);
        c.messageBuilder(View.class, 8, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((m, b) -> b.writeUtf(JSON.toJson(m), 8192))
                .decoder(b -> JSON.fromJson(b.readUtf(8192), View.class))
                .consumerMainThread(
                        (m, ctx) ->
                                DistExecutor.unsafeRunWhenOn(
                                        Dist.CLIENT, () -> () -> OnlineClient.view(m)))
                .add();
        up(9, Sound.class, Sound::write, Sound::read, OnlineDuels::audio);
        c.messageBuilder(StageAudio.class, 10, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((m, b) -> m.sound().write(b))
                .decoder(b -> new StageAudio(Sound.read(b)))
                .consumerMainThread(
                        (m, ctx) ->
                                DistExecutor.unsafeRunWhenOn(
                                        Dist.CLIENT, () -> () -> OnlineClient.audio(m.sound())))
                .add();
        up(
                11,
                Words.class,
                (m, b) -> {
                    b.writeUUID(m.id());
                    b.writeByte(m.turn());
                    b.writeUtf(m.text(), 384);
                },
                b -> new Words(b.readUUID(), b.readUnsignedByte(), b.readUtf(384)),
                OnlineDuels::words);
        c.messageBuilder(Download.class, 12, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(
                        (m, b) -> {
                            b.writeUUID(m.id());
                            b.writeVarInt(m.size());
                            b.writeVarInt(m.offset());
                            b.writeByteArray(m.data());
                        })
                .decoder(
                        b ->
                                new Download(
                                        b.readUUID(),
                                        b.readVarInt(),
                                        b.readVarInt(),
                                        b.readByteArray(24000)))
                .consumerMainThread(
                        (m, ctx) ->
                                DistExecutor.unsafeRunWhenOn(
                                        Dist.CLIENT, () -> () -> OnlineClient.download(m)))
                .add();
        c.messageBuilder(AdminProfile.class, 13, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((m, b) -> b.writeUtf(JSON.toJson(m.profile()), 2048))
                .decoder(b -> new AdminProfile(JSON.fromJson(b.readUtf(2048), JudgeProfile.class)))
                .consumerMainThread(
                        (m, ctx) ->
                                DistExecutor.unsafeRunWhenOn(
                                        Dist.CLIENT, () -> () -> OnlineClient.admin(m.profile())))
                .add();
        up(
                14,
                AdminEdit.class,
                (m, b) -> {
                    b.writeUtf(JSON.toJson(m.profile()), 2048);
                    b.writeUtf(m.key(), 512);
                    b.writeBoolean(m.test());
                },
                b ->
                        new AdminEdit(
                                JSON.fromJson(b.readUtf(2048), JudgeProfile.class),
                                b.readUtf(512),
                                b.readBoolean()),
                OnlineDuels::adminEdit);
        c.messageBuilder(Notice.class, 15, NetworkDirection.PLAY_TO_CLIENT)
                .encoder((m, b) -> b.writeUtf(m.text(), 300))
                .decoder(b -> new Notice(b.readUtf(300)))
                .consumerMainThread(
                        (m, ctx) ->
                                DistExecutor.unsafeRunWhenOn(
                                        Dist.CLIENT, () -> () -> OnlineClient.notice(m.text())))
                .add();
        up(
                16,
                Saved.class,
                (m, b) -> b.writeUUID(m.id()),
                b -> new Saved(b.readUUID()),
                (p, m) -> ServerRecordings.received(p, m.id()));
    }

    public static void toServer(Object msg) {
        BattleNetwork.CHANNEL.sendToServer(msg);
    }

    static void send(ServerPlayer p, Object msg) {
        if (p != null && !p.hasDisconnected() && BattleNetwork.present(p.connection.connection))
            BattleNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), msg);
    }

    static void relay(ServerPlayer p, Sound msg) {
        send(p, new StageAudio(msg));
    }

    private OnlineNetwork() {}
}

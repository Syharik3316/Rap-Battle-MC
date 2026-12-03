package ru.minemod.rapbattle;

import java.util.UUID;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import ru.minemod.rapbattle.client.BattleClient;

public final class BattleNetwork {
    public static final int MAX_VERSE = 384;
    private static final String VERSION = "6";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        ResourceLocation.fromNamespaceAndPath(RapBattle.ID, "duel"), () -> VERSION, VERSION::equals, VERSION::equals);

    public record State(UUID battleId, String phase, int mobEntityId, String mobName,
                        int tier, int wins, List<String> prompts, List<String> mobVerses, List<List<String>> playerRhymes, String reason,
                        String judgeName, String quote, String roast, int cold, boolean llm) {
        private void write(FriendlyByteBuf buf) {
            buf.writeUUID(battleId);
            buf.writeUtf(phase, 12);
            buf.writeVarInt(mobEntityId);
            buf.writeUtf(mobName, 128);
            buf.writeByte(tier);
            buf.writeVarInt(wins);
            for (int i = 0; i < tier; i++) {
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
        }

        private static State read(FriendlyByteBuf buf) {
            UUID id = buf.readUUID();
            String phase = buf.readUtf(12);
            int entity = buf.readVarInt();
            String name = buf.readUtf(128);
            int tier = readCount(buf);
            int wins = buf.readVarInt();
            var prompts = new java.util.ArrayList<String>(tier);
            var verses = new java.util.ArrayList<String>(tier);
            var cues = new java.util.ArrayList<List<String>>(tier);
            for (int i = 0; i < tier; i++) {
                prompts.add(buf.readUtf(64));
                verses.add(buf.readUtf(MAX_VERSE));
                cues.add(List.of(buf.readUtf(32), buf.readUtf(32), buf.readUtf(32), buf.readUtf(32)));
            }
            return new State(id, phase, entity, name, tier, wins, List.copyOf(prompts), List.copyOf(verses), List.copyOf(cues),
                buf.readUtf(1024), buf.readUtf(128), buf.readUtf(160), buf.readUtf(256), buf.readByte(), buf.readBoolean());
        }
    }

    public record Take(String transcript, int voice, int rhythm, int rhymeHits) {
        public Take(String transcript, int voice, int rhythm) {
            this(transcript, voice, rhythm, 0);
        }
    }

    private static int readCount(FriendlyByteBuf buf) {
        int count = buf.readUnsignedByte();
        if (count < 1 || count > 3) throw new IllegalArgumentException("Invalid round count");
        return count;
    }

    private record Submission(UUID battleId, List<Take> takes) {
        private void write(FriendlyByteBuf buf) {
            buf.writeUUID(battleId);
            if (takes.isEmpty() || takes.size() > 3) throw new IllegalArgumentException("Invalid round count");
            buf.writeByte(takes.size());
            for (Take take : takes) {
                buf.writeUtf(take.transcript(), MAX_VERSE);
                buf.writeByte(take.voice());
                buf.writeByte(take.rhythm());
                buf.writeByte(take.rhymeHits());
            }
        }

        private static Submission read(FriendlyByteBuf buf) {
            UUID id = buf.readUUID();
            int count = readCount(buf);
            var takes = new java.util.ArrayList<Take>(count);
            for (int i = 0; i < count; i++) {
                takes.add(new Take(buf.readUtf(MAX_VERSE), buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readUnsignedByte()));
            }
            return new Submission(id, List.copyOf(takes));
        }
    }

    private record Leave(UUID battleId) {}

    static void register() {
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
    }

    static void send(ServerPlayer player, State state) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), state);
    }

    public static void submit(UUID battleId, List<Take> takes) {
        CHANNEL.sendToServer(new Submission(battleId, List.copyOf(takes)));
    }

    public static void leave(UUID battleId) {
        CHANNEL.sendToServer(new Leave(battleId));
    }
}

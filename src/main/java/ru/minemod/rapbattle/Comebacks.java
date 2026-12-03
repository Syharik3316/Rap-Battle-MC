package ru.minemod.rapbattle;

import java.util.UUID;
import java.util.regex.Pattern;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import ru.minemod.rapbattle.client.BattleClient;

public final class Comebacks {
    public record Cue(UUID id, int round, String heard, int hits) {}
    public record Line(UUID id, int round, String line) {}
    public record Played(UUID id, int round) {}
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private Comebacks() {}

    static void register() {
        var channel = BattleNetwork.CHANNEL;
        channel.messageBuilder(Cue.class, 17, NetworkDirection.PLAY_TO_SERVER)
            .encoder((m,b) -> { b.writeUUID(m.id()); b.writeByte(m.round()); b.writeUtf(m.heard(),384); b.writeByte(m.hits()); })
            .decoder(b -> new Cue(b.readUUID(), b.readUnsignedByte(), b.readUtf(384), b.readUnsignedByte()))
            .consumerMainThread((m,c) -> BattleManager.comeback(c.get().getSender(),m)).add();
        channel.messageBuilder(Line.class, 18, NetworkDirection.PLAY_TO_CLIENT)
            .encoder((m,b) -> { b.writeUUID(m.id()); b.writeByte(m.round()); b.writeUtf(m.line(),96); })
            .decoder(b -> new Line(b.readUUID(), b.readUnsignedByte(), b.readUtf(96)))
            .consumerMainThread((m,c) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> BattleClient.reply(m))).add();
        channel.messageBuilder(Played.class, 19, NetworkDirection.PLAY_TO_SERVER)
            .encoder((m,b) -> { b.writeUUID(m.id()); b.writeByte(m.round()); })
            .decoder(b -> new Played(b.readUUID(), b.readUnsignedByte()))
            .consumerMainThread((m,c) -> BattleManager.played(c.get().getSender(),m)).add();
    }

    static String fallback(Cue cue) {
        String hook = WORD.matcher(cue.heard()).results().map(m -> m.group())
            .filter(w -> w.length() >= 4 && w.length() <= 16).reduce((a,b) -> b).orElse("");
        if (hook.isEmpty()) return cue.hits() >= 2 ? "Ты в бит попал, а микрофон мой!" : "Твой бит в лесу, я за ним не пойду!";
        return switch (Math.floorMod(cue.id().hashCode() + cue.round(),3)) {
            case 0 -> "«" + hook + "»? Унесите этот лут!";
            case 1 -> "«" + hook + "» — вот пароль от твоих сундуков!";
            default -> "«" + hook + "»? И за это тебе дали бит?";
        };
    }

    static String clean(String line, String fallback) {
        String s = line.strip();
        long words = WORD.matcher(s).results().count();
        return words >= 3 && words <= 12 && s.length() <= 96 && s.lines().count() == 1
            && s.chars().noneMatch(c -> Character.isISOControl(c) || "§{}<>".indexOf(c) >= 0) ? s : fallback;
    }

    public static String replaceLast(String verse, String line) {
        return verse.substring(0, verse.lastIndexOf('\n') + 1) + line;
    }
}

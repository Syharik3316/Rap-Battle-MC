package ru.minemod.rapbattle;

import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Mob;

final class MobThoughts {
    private MobThoughts() {}

    static String text(Mob mob, String event) {
        String species = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath();
        return switch (species) {
            case "sheep" -> phrase(mob, event, "Интересно, можно ли жевать в долю?", "Сейчас будет шерстяной флоу.",
                "О нет, я же ещё после прошлого куплета линяю!");
            case "creeper" -> phrase(mob, event, "Дыши ровно. Никаких сюрпризов.", "Раз, два, три, бабах!", "Ой. Я знаю этот отсчёт.");
            case "skeleton", "stray" -> phrase(mob, event, "Кто-нибудь слышал мой костяной бас?", "Лук на пол. Сейчас читаю.",
                "Я пас. Можно просто сложиться в кучку?");
            case "cow", "mooshroom" -> phrase(mob, event, "А сколько тактов в одном му?", "Сейчас будет молочный бас.",
                "Я узнаю этот бит. Спасите ведро!");
            case "zombie", "husk", "drowned" -> phrase(mob, event, "Мозги потом. Сначала репетиция.", "Наконец-то кто-то слушает.",
                "Опять? Я даже от прошлого раза не ожил.");
            case "ender_dragon" -> phrase(mob, event, "Башни сегодня в строю.", "Весь Край замолчал. Начинаем.", "Мне хватило одного куплета.");
            case "wither" -> phrase(mob, event, "Две головы хотят припев. Третья против.", "Три голоса. Одна сцена.",
                "Все трое за то, чтобы закончить прямо сейчас.");
            default -> phrase(mob, event, "Хорошо бы сегодня без баттлов.", "Ладно, один куплет. Потом по делам.",
                "Этот голос я уже слышал. У меня ни шанса.");
        };
    }

    private static String phrase(Mob mob, String event, String idle, String battle, String mastered) {
        return switch (event) {
            case "battle" -> mob.getRandom().nextBoolean() ? battle : "Кто включил бит? Я вообще-то был занят.";
            case "mastered" -> mob.getRandom().nextBoolean() ? mastered : "Пощади. Я даже микрофон не брал!";
            default -> mob.getTarget() != null ? "Вижу цель. Сначала подойду поближе." : idle;
        };
    }

    static void remember(net.minecraft.server.level.ServerPlayer player, Mob mob, boolean won) {
        long time = player.server.overworld().getGameTime();
        var story = BattleMastery.child(BattleMastery.child(player.getPersistentData(),
            net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG), "rapbattle_story");
        story.putString("opponent", mob.getType().getDescription().getString());
        story.putUUID("source", mob.getUUID());
        story.putBoolean("won", won);
        story.putLong("expires", time + 24000);
        if (!won) BattleMastery.child(mob.getPersistentData(), "rapbattle_boasts").putLong(player.getStringUUID(), time + 100);
    }

    static void tick(MinecraftServer server, int tick) {
        if (tick % 90 != 0) return;
        var spoken = new java.util.HashSet<Integer>();
        for (var player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator() || BattleManager.frozen(player.serverLevel()) || BattleManager.performing(player) || OnlineDuels.onStage(player)) continue;
            List<Mob> nearby = player.serverLevel().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(9),
                mob -> mob.isAlive() && !spoken.contains(mob.getId()) && mob.hasLineOfSight(player));
            long now = server.overworld().getGameTime();
            var victor = nearby.stream().filter(mob -> {
                var boasts = mob.getPersistentData().getCompound("rapbattle_boasts");
                return boasts.contains(player.getStringUUID()) && now >= boasts.getLong(player.getStringUUID());
            }).min(java.util.Comparator.comparingDouble(mob -> mob.distanceToSqr(player)));
            if (victor.isPresent()) {
                Mob mob = victor.get();
                mob.getPersistentData().getCompound("rapbattle_boasts").putLong(player.getStringUUID(), now + 800);
                BattleNetwork.thought(player, mob, MobBoasts.line(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString(), mob.getName().getString()));
                spoken.add(mob.getId());
                continue;
            }
            if (!nearby.isEmpty() && player.getRandom().nextInt(3) == 0) {
                Mob mob = nearby.get(player.getRandom().nextInt(nearby.size()));
                spoken.add(mob.getId());
                var story = player.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG).getCompound("rapbattle_story");
                if (now < story.getLong("expires") && now >= story.getLong("next") && story.hasUUID("source")
                        && !mob.getUUID().equals(story.getUUID("source"))) {
                    String who = story.getString("opponent");
                    String gossip = story.getBoolean("won") ? "Говорят, " + who + " после тебя микрофон выставил на продажу."
                        : who + " уже всем рассказал про ваш баттл. Мне два раза.";
                    BattleNetwork.thought(player, mob, gossip);
                    story.putLong("next", now + 1600);
                } else BattleNetwork.thought(player, mob, text(mob, "idle"));
            }
        }
    }
}

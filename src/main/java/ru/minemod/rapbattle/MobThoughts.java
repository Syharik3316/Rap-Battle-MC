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

    static void tick(MinecraftServer server, int tick) {
        if (tick % 90 != 0) return;
        var spoken = new java.util.HashSet<Integer>();
        for (var player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator() || BattleManager.frozen(player.serverLevel()) || player.getRandom().nextInt(3) != 0) continue;
            List<Mob> nearby = player.serverLevel().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(9),
                mob -> mob.isAlive() && !spoken.contains(mob.getId()) && player.hasLineOfSight(mob));
            if (!nearby.isEmpty()) {
                Mob mob = nearby.get(player.getRandom().nextInt(nearby.size()));
                spoken.add(mob.getId());
                BattleNetwork.thought(mob, text(mob, "idle"));
            }
        }
    }
}

package ru.minemod.rapbattle;

import java.util.List;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;

enum BossBattle {
    DRAGON("dragon", "anxiety", 162, List.of(
        bar("портал", "Ты бросил жемчуг, портал задрожал", "Я слышала каждый твой шаг по скале", "Под башнями Края твой факел пропал", "Здесь голос один отвечает тебе"),
        bar("кристаллы", "Мои кристаллы рассыпались в такт", "Смотри, как их свет ползёт по рукам", "Ты думал, стрелой развяжешь контракт", "Теперь этот куплет дописывай сам"),
        bar("дыхание", "Я выпустила фиолетовый дым", "Он лёг на обсидиан, словно печать", "Ты прячешься с рифмой за краем земли", "Я выжду полтакта и выйду читать"),
        bar("пикирование", "С макушки последней колонны нырну", "Я крылья сложу ровно в паузу бита", "Ты знаешь, как падать в немую дыру", "А знаешь, как рифма звучит с дефицитом?"),
        bar("яйцо", "Весь Край замер, я вижу твоё лицо", "Ни башни, ни крыльев, один микрофон", "Возьми свой последний такт и яйцо", "Но помни, кто первый вписал себя в фон"))),

    WITHER("wither", "error", 180, List.of(
        bar("песок душ", "Ты сам начертил мой скелет на песке", "Три черепа сверху, и зал закипел", "Я слышу, как цепь дребезжит на руке", "Ну что, автор сцены, такой ты хотел?"),
        bar("три головы", "Слева мой бас, справа скрежет костей", "Средняя голова ведёт припев", "Можешь попробовать читать быстрей", "Мы втроём услышим, где ты не успел"),
        bar("броня", "От стрел под бронёй остаётся лишь стук", "Твой арсенал разобрался в песок", "А рифму, попробуй, не выбьешь из рук", "Слова пробивают и чёрный нагрудник"),
        bar("звезда", "Гаснет последняя лампа в тоннеле", "Чёрная кость отбивает размер", "Пускай обо мне строки написать не успели", "Моя звезда всё ещё держит эфир")));

    final String id;
    final BattleTimeline.Beat track;
    final List<VerseBook.Bar> bars;

    BossBattle(String id, String track, int bpm, List<VerseBook.Bar> bars) {
        this.id = id;
        this.track = new BattleTimeline.Beat(track, bpm);
        this.bars = bars;
    }

    private static VerseBook.Bar bar(String theme, String... lines) {
        return new VerseBook.Bar(theme, String.join("\n", lines));
    }

    static BossBattle of(Mob mob) {
        if (mob.getType() == EntityType.ENDER_DRAGON) return DRAGON;
        if (mob.getType() == EntityType.WITHER) return WITHER;
        return null;
    }
}

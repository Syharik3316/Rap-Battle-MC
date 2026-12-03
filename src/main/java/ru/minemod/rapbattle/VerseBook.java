package ru.minemod.rapbattle;

import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.Random;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;

final class VerseBook {
    record Bar(String word, String text) {}

    private static Bar bar(String word, String first, String second, String third, String fourth) {
        return new Bar(word, String.join("\n", first, second, third, fourth));
    }

    private static final List<Bar> CYPHER = List.of(
        bar("кирка", "За стеной у меня стучит кирка", "Раз и два — ни одного косяка",
                    "Ты копнул под себя, чтоб эффектно уйти", "Теперь твой сольник на минус пяти"),
        bar("маяк", "По лучу ко мне явился моряк", "Думал — сцена, а это маяк",
                    "Ты построил повыше на блок", "Но забыл положить изумруд под замок"),
        bar("редстоун", "Редстоун под сценой — жила", "Даже лампа в припев зажглась",
                    "Ты забыл подключить рычаг", "Но свалил на серверный лаг"),
        bar("портал", "Чиркнул огнивом — открылся портал", "Ты зашёл за битом и пропал",
                    "Чат спросил, как прошли гастроли", "Пишешь с крыши Незера: «Я в контроле»"),
        bar("верстак", "Слышишь стук? Это мой верстак", "Крафчу строки по восемь за такт",
                    "Ты сложил три доски и цветок", "Получился опять потолок"),
        bar("обсидиан", "Я держу этот зал, обсидиан", "Ты грозил мне сломать барабан",
                    "Деревянной киркой по стене", "Увидимся где-то к весне"),
        bar("фонарь", "На цепи закачался фонарь", "Вышел в круг деревенский звонарь",
                    "Ты сказал, что затмишь весь квартал", "Первый факел тебя обогнал"),
        bar("вагонетка", "По рельсам несётся вагонетка", "Наш бас разбудил твоего соседа",
                    "Ты крикнул «Машинист, тормози!»", "Я в печке, браток, сам вези")
    );

    static List<Bar> signature(String species, boolean passive) {
        return switch (species) {
            case "ender_dragon" -> List.of(
                bar("кристалл", "На столбе подпевает кристалл", "Ты полез на мой трон и упал",
                    "Шлем летит, за ним алмаз", "Это Край, тут один показ"),
                bar("край", "Весь Край облетел — где твой след?", "Эндерняк передал мне привет",
                    "Ты наклеил на элитры звезду", "Но свой рейс объявил на ходу"));
            case "wither", "wither_skeleton" -> List.of(
                bar("череп", "Три башки — тройной куплет", "Три припева — твой ответ?",
                    "Череп свистнул над лицом", "Мой бэк-вокал снёс дом с крыльцом"),
                bar("песок", "Этот песок помнит каждый мой шаг", "Каждая душа подпевала в такт",
                    "Ты принёс мне четвёртый череп", "Но на фите закрыты двери"));
            case "warden" -> List.of(
                bar("скалк", "Скалк под ногой уловил твой испуг", "Даже на шифте услышал твой стук",
                    "Спрячься за шерсть, затаи дыханье", "Пульс выдаёт всё твоё выступленье"),
                bar("тишина", "Тишина. Я услышал глоток", "В темноте задрожал потолок",
                    "Кто тут басил, пока я дремал?", "Я открыл рот — и закончился зал"));
            case "creeper" -> List.of(
                bar("фитиль", "Слышишь «с-с-с»? Это мой фитиль", "Я шепчу, а с деревьев пыль",
                    "Ты хотел сдать мне комнату тут?", "Я беру её вместе с грунтом, друг"),
                bar("воронка", "На месте студии яма", "В воронку уехала рама",
                    "Ты считал, что попал в чарты", "Но пропал даже с карты"),
                bar("порох", "У меня в кармане порох", "А в твоём кармане шорох",
                    "Подошёл к тебе без стука", "И теперь тут площадь звука"));
            case "skeleton", "stray", "pillager" -> List.of(
                bar("тетива", "Поёт тетива, затихает листва", "Я стрелой подчеркнул твои два первых слова",
                    "Ты забыл свой припев у сосны", "Подойди и сними со стены"),
                bar("мишень", "Я повесил мишень на берёзе", "Три стрелы — все остались в гипнозе",
                    "Ты надел золотой нагрудник", "Я навестил твой будильник"));
            case "zombie", "drowned", "husk", "zombie_villager", "zombified_piglin" -> List.of(
                bar("рассвет", "Мне рассвет заказал концерт", "Приглашенье сгорело в момент",
                    "Я на бис выхожу под навес", "Ты на солнце стоишь. Ну и блеск"),
                bar("лопата", "На плече у меня лопата", "Я копал этот бит до заката",
                    "Ты просил мне добавить низов", "Вот ещё шесть метров басов"));
            case "cow", "mooshroom" -> List.of(
                bar("ведро", "Ты подставил ведро — молоко?", "Я в него промычала легко",
                    "Эхо вышло гулять за село", "Ты забыл, за чем нёс ведро"),
                bar("рога", "Два рога — два динамика в ряд", "Бас качнул твой пшеничный склад",
                    "Ты спросил, где в деревне диджей", "Я жую и киваю: «Налей»"));
            case "sheep" -> List.of(
                bar("руно", "Белым снегом лежало руно", "Ты из шерсти построил кино",
                    "На экране один только я", "Даже титры — фамилия «Бя»"),
                bar("ножницы", "Твои ножницы дали щелчок", "Я на стрижке нашла минусок",
                    "Ты пришёл за ковром на обед", "А унёс мой концертный билет"));
            case "chicken" -> List.of(
                bar("перо", "Ты стащил у меня перо", "Думал, пишется рэп хитро",
                    "Я снесла с той поры три яйца", "А у строчки ещё нет конца"),
                bar("зерно", "Клювом в миску — раз, два, три", "Я зерно сортирую, смотри",
                    "Ты просил показать барабан", "Это завтрак. А ты что достал?"));
            case "pig" -> List.of(
                bar("седло", "Ты надел на меня седло", "Думал, с транспортом повезло",
                    "Я доела морковку тайком", "Так что дальше, наездник, пешком"),
                bar("пятачок", "Пятачок закопался в грязи", "Ты сказал мне «свинью не вози»",
                    "Бас пошёл от копыт по двору", "Кто теперь номер первый в хлеву?"));
            case "bee" -> List.of(
                bar("улей", "Слышишь улей? Гудит хоровод", "Мы фасуем по баночкам мёд",
                    "Ты пустил много дыма в народ", "Где хоть капля, мой пчеловод?"),
                bar("соты", "В наших сотах по сотне нот", "В каждой банке припев живёт",
                    "Ты залез за бесплатным битом", "Убегаешь с распухшим лицом"));
            case "wolf" -> List.of(
                bar("луна", "Ты кидаешь мне кость. Мне сцена нужна", "Мой припев подхватила луна",
                    "Ты свистнул: «К ноге!» и притих", "Весь лес воет мой новый стих"),
                bar("стая", "Моя стая за дальней рекой", "Отвечает на каждый вой",
                    "Ты один раз позвал за собой", "Эхо тоже ушло со мной"));
            case "enderman", "endermite", "shulker" -> List.of(
                bar("жемчуг", "Жемчуг разбился о дальний гранит", "Я исчез, но играет мой бит",
                    "Ты поставил капкан у ворот", "Я унёс твой подъезд в огород"),
                bar("пустота", "Пустота между нами глотает слова", "Вдруг за левым плечом зашуршала трава",
                    "Ты построил сарай и уснул", "Угадай, кто твой блок утянул"));
            case "spider", "cave_spider", "silverfish" -> List.of(
                bar("нить", "Нить за нитью качается сеть", "Я плету, ты учился висеть",
                    "Ты хотел в паутине поймать мой мотив", "А поймал подписку на мой эксклюзив"),
                bar("шахта", "В старой шахте из балок партер", "Я повыше, а ты землемер",
                    "Ты попал на мой сет без билета", "К выходу тоже протянута сетка"));
            case "slime", "magma_cube" -> List.of(
                bar("прыжок", "От земли до строки мой прыжок", "Твой меч сделал быстрый щелчок",
                    "Думал, соло закончилось тут?", "Мои мелкие бэки поют"),
                bar("куб", "Мой куб распадается в хор", "Ты замахнулся — пошёл перебор",
                    "Был один, стало целых четыре", "Объясни бухгалтерии в тире"));
            case "blaze", "ghast", "piglin", "piglin_brute", "hoglin", "zoglin", "strider" -> List.of(
                bar("лава", "Лава бурлит в котле", "Бас запекли на угле",
                    "Ты хотел разогреть толпу", "Я здесь просто кашу варю"),
                bar("базальт", "Базальт под ногами трещит в унисон", "Я настроил на нем камертон",
                    "Ты спустился в ад за огнём", "Чуть согрелся — и сразу домой"));
            case "guardian", "elder_guardian", "squid", "glow_squid", "cod", "salmon", "pufferfish",
                 "tropical_fish", "turtle", "axolotl", "dolphin", "tadpole", "frog" -> List.of(
                bar("прилив", "Прилив поднимает мотив со дна", "Бочку качнула большая волна",
                    "Ты нырнул за последней строкой", "Пузырьки допевают с тобой"),
                bar("коралл", "Под водою шумит мой квартал", "Бас качает живой коралл",
                    "Ты на сцене кричал «Я звезда»", "Только звёзды морские сюда"));
            case "iron_golem", "ravager", "vindicator", "evoker", "vex", "villager", "wandering_trader",
                 "witch", "illusioner" -> List.of(
                bar("изумруд", "Изумруд на прилавок — продам микрофон", "Ты за репу хотел купить стадион",
                    "Я посмотрел и вздохнул: «Хм-м»", "Даже скидка не лечит проблем"),
                bar("колокол", "Колокол в полночь поднял весь народ", "Ты подумал, начался налёт",
                    "Это просто диджей у ворот", "Ещё раз дёрни — и будет дроп"));
            default -> passive ? List.of(
                    bar("трава", "После ливня примята трава", "Я по следу нашёл твои два сапога",
                    "Ты пытался бесшумно пройти", "Но шнурки отбивали биты"),
                    bar("тропа", "Эта тропа убегает в лес", "Каждый куст подпевает без пьес",
                    "Ты назвал этот лес тишиной", "Сядь на пень. Второй такт за тобой")) : CYPHER;
        };
    }

    static RhymeDeck.Plan draw(ServerPlayer player, Mob mob, int tier) {
        CompoundTag persisted = BattleMastery.child(player.getPersistentData(), Player.PERSISTED_NBT_TAG);
        var type = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        CompoundTag history = BattleMastery.child(BattleMastery.child(persisted, "rapbattle_rhymes"),
            type.toString());
        String recent = history.getString("recent");
        MobCategory category = mob.getType().getCategory();
        boolean passive = category == MobCategory.CREATURE || category == MobCategory.AMBIENT;
        var candidates = new java.util.ArrayList<>(signature(type.getPath(), passive));
        candidates.addAll(EncoreVerses.forMob(type.getPath(), passive));
        var cyphers = new java.util.ArrayList<>(CYPHER);
        cyphers.addAll(EncoreVerses.forMob(type.getPath(), false));
        var unavailable = recentCues(player);
        unavailable.addAll(words(recent));
        RhymeDeck.Plan plan = RhymeDeck.draw(candidates, cyphers, tier, unavailable,
            words(history.getString("older")), new Random(mob.getRandom().nextLong()));
        history.putString("older", recent);
        history.putString("recent", String.join(" ", plan.history()));
        return plan;
    }

    static RhymeDeck.Plan draw(String species, boolean passive, int tier, Set<String> recent, Set<String> older, Random random) {
        return RhymeDeck.draw(signature(species, passive), CYPHER, tier, recent, older, random);
    }

    private static CompoundTag cueMemory(ServerPlayer player) {
        return BattleMastery.child(player.getPersistentData(), Player.PERSISTED_NBT_TAG);
    }

    static Set<String> recentCues(ServerPlayer player) {
        return new HashSet<>(words(cueMemory(player).getString("rapbattle_recent_cues")));
    }

    static void remember(ServerPlayer player, List<String> cues) {
        var tag = cueMemory(player);
        var queue = new java.util.ArrayDeque<String>();
        for (String word : tag.getString("rapbattle_recent_cues").split(" ")) {
            if (!word.isEmpty()) queue.addLast(word);
        }
        for (String cue : cues) {
            String word = RhymeDeck.ending(cue);
            if (!word.isEmpty()) queue.addLast(word);
        }
        while (queue.size() > 120) queue.removeFirst();
        tag.putString("rapbattle_recent_cues", String.join(" ", queue));
    }

    private static Set<String> words(String stored) {
        return stored.isEmpty() ? Set.of() : new HashSet<>(List.of(stored.split(" ")));
    }
}

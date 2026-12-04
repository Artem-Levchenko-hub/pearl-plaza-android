package ru.pearl.walk;

import java.util.Locale;
import java.util.regex.Pattern;

/** Invitations to shared activities that the district can actually stage. */
enum NpcOuting {
    HAY_LEAP("Прыжок в стог", "прыгнуть вместе в стог у Коновалова",
            "(?:прыг\\p{L}*|спрыг\\p{L}*).*(?:крыш\\p{L}*|стог\\p{L}*)|крыш\\p{L}*.*стог\\p{L}*|стог\\p{L}*.*(?:прыг\\p{L}*|спрыг\\p{L}*)"),
    COFFEE("Кофе в Плазе", "выпить кофе в кофейне на первом этаже Плазы",
            "кофе(?:йн\\p{L}*|шоп\\p{L}*)?|капучино|латте|эспрессо"),
    BENCH("Отдых на скамейке", "посидеть на скамейке у южного входа",
            "посид\\p{L}*|сядем|присядем|скамей\\p{L}*|лавочк\\p{L}*"),
    STRETCH("Разминка", "размяться на площадке у Плазы",
            "размин\\p{L}*|разомн\\p{L}*|растяж\\p{L}*|зарядк\\p{L}*"),
    JOG("Пробежка", "пробежаться по району",
            "пробеж\\p{L}*|побег\\p{L}*|бегать|побежали|бегом"),
    SWIM("Купание в канале", "вместе поплавать у спуска к Матисову каналу",
            "поплав\\p{L}*|поплыв\\p{L}*|купать\\p{L}*|искупа\\p{L}*|плавани\\p{L}*|нырн\\p{L}*"),
    DANCE("Танец на площади", "потанцевать на площади у Плазы",
            "танц\\p{L}*|потанц\\p{L}*|станцу\\p{L}*"),
    ELEPHANT("Визит к слону", "сходить ко слону во дворе школы №547",
            "слон\\p{L}*"),
    WINDOW("Музыка у окна", "послушать запись у светящегося окна отдела полиции",
            "(?:послуш\\p{L}*|музык\\p{L}*|запис\\p{L}*).*(?:окн\\p{L}*|полиц\\p{L}*|участк\\p{L}*)|(?:окн\\p{L}*|полиц\\p{L}*|участк\\p{L}*).*(?:послуш\\p{L}*|музык\\p{L}*|запис\\p{L}*)"),
    WALK("Прогулка у канала", "прогуляться вдоль Матисова канала",
            "прогул\\p{L}*|прогуля\\p{L}*|погуля\\p{L}*|пройдемся");

    private static final Pattern INVITATION = words("дава(?:й|йте)|вместе|пошли|пойдем(?:те)?|погнали|"
            + "хочешь|будешь|сходим|со мной|компани\\p{L}*|посидим|прогуляемся|поплаваем|потанцуем|пробежимся|побежали|"
            + "го|айда|идем|составишь");
    private static final Pattern CANCELLATION = words("отмен\\p{L}*|передумал\\p{L}*|давай не будем|"
            + "закончим на этом|с меня хватит|не пойду");

    final String title, request;
    private final Pattern subject;

    NpcOuting(String title, String request, String subject) {
        this.title = title;
        this.request = request;
        this.subject = words(subject);
    }

    static NpcOuting invitation(String line) {
        String speech = normalized(line);
        if (CANCELLATION.matcher(speech).find() || !INVITATION.matcher(speech).find()) return null;
        for (NpcOuting outing : values()) if (outing.subject.matcher(speech).find()) return outing;
        return null;
    }

    static boolean asksToStop(String line) { return CANCELLATION.matcher(normalized(line)).find(); }

    String conversationScene() {
        switch (this) {
            case HAY_LEAP: return "Вы вдвоём приземлились в стог у Коновалова. Можно поговорить об ощущениях в полёте.";
            case COFFEE: return "Вы пьёте кофе у двух стоек в Плазе. Можно спросить о вкусах или любимом месте для встреч.";
            case BENCH: return "Вы отдохнули на скамье у входа. Можно обсудить, где приятно делать паузу в районе.";
            case STRETCH: return "Вы только что сделали разминку. Можно обсудить, какие упражнения помогают взбодриться.";
            case JOG: return "Вы пробежались по району. Можно спросить, где собеседник любит бегать или как выбирает темп.";
            case SWIM: return "Вы вместе поплавали и вернулись на берег канала. Можно поговорить о плавании.";
            case DANCE: return "Вы вместе потанцевали на площади. Можно спросить, под какую музыку потанцевать в следующий раз.";
            case ELEPHANT: return "Вы только что побывали у слона во дворе школы. Слон спросил, как настроение.";
            case WINDOW: return "Вы дослушали запись у светящегося окна. Можно спросить, какая музыка обычно поднимает настроение.";
            case WALK: return "Вы дошли до набережной Матисова канала. Можно обсудить любимые маршруты для прогулки.";
            default: throw new AssertionError(this);
        }
    }

    private static String normalized(String line) {
        return NpcAgent.clean(line).toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private static Pattern words(String pattern) {
        return Pattern.compile("(?<!\\p{L})(?:" + pattern + ")(?!\\p{L})");
    }
}

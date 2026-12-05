package ru.pearl.walk;

/** A short, offline exchange tied to motion during a particular boat trip. */
final class BoatDialogue {
    enum Line {
        QUESTION("Денис", "А тебе когда-нибудь веслом по пизде давали?", 3.18),
        REPLY("Пассажирка", "Что вы себе позволяете?", 2.00),
        ANSWER("Денис", "Да я так разговор поддержать хотел.", 2.95);

        final String speaker, text;
        final double duration;

        Line(String speaker, String text, double duration) {
            this.speaker = speaker;
            this.text = text;
            this.duration = duration;
        }
    }

    private static final double ROWING_SECONDS = 8;
    private static final Line[] LINES = Line.values();
    private static final double END = ROWING_SECONDS + Line.QUESTION.duration + Line.REPLY.duration + Line.ANSWER.duration;
    private static final float COMPLETED = -1f;
    private double elapsed;

    void step(float dt, boolean rowing) {
        if (rowing || elapsed >= ROWING_SECONDS) elapsed = Math.min(END, elapsed + dt);
    }

    Line line() {
        double time = elapsed - ROWING_SECONDS;
        if (time < 0 || elapsed >= END) return null;
        for (Line line : LINES) {
            if (time < line.duration) return line;
            time -= line.duration;
        }
        return null;
    }

    float lineSeconds() {
        double time = elapsed - ROWING_SECONDS;
        if (time < 0 || elapsed >= END) return 0;
        for (Line line : LINES) {
            if (time < line.duration) return (float) time;
            time -= line.duration;
        }
        return 0;
    }

    boolean finished() { return elapsed >= END; }

    float snapshot() { return finished() ? COMPLETED : (float) elapsed; }

    void restore(float seconds) { elapsed = seconds == COMPLETED ? END : Math.max(0, Math.min(END, seconds)); }
}

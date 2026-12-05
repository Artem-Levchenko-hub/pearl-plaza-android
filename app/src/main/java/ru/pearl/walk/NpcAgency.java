package ru.pearl.walk;

import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Snapshot of the autonomous choices the district currently offers to nearby residents. */
final class NpcAgency {
    static final int MAX_BATCH = 4;

    private enum Family { BASIC, DAILY, MOBILITY }

    enum Action {
        ROUTE, HURRY, WAIT, LOOK_AROUND, APPROACH, GREET,
        COFFEE(Family.DAILY), BENCH(Family.DAILY), PHONE(Family.DAILY), STRETCH(Family.DAILY),
        MEET(Family.DAILY), READ_SIGN(Family.DAILY),
        DRIVE_CAR(Family.MOBILITY), RIDE_MOTORCYCLE(Family.MOBILITY), RIDE_BIKE(Family.MOBILITY),
        RIDE_SCOOTER(Family.MOBILITY), SWIM(Family.MOBILITY), PADDLE(Family.MOBILITY);

        final boolean daily, mobility;

        Action() { this(Family.BASIC); }

        Action(Family family) {
            daily = family == Family.DAILY;
            mobility = family == Family.MOBILITY;
        }
    }

    static final class Resident {
        final int id;
        final NpcDialogue.Actor actor;
        final String activity;
        final NpcAgent.Mood mood;
        final float distance;
        final Set<Action> allowed;
        final Action previousDailyChoice;

        Resident(int id, NpcDialogue.Actor actor, String activity, NpcAgent.Mood mood, float distance,
                 EnumSet<Action> allowed) {
            this(id, actor, activity, mood, distance, allowed, null);
        }

        Resident(int id, NpcDialogue.Actor actor, String activity, NpcAgent.Mood mood, float distance,
                 EnumSet<Action> allowed, Action previousDailyChoice) {
            if (id < 0 || !Float.isFinite(distance) || distance < 0f || allowed.isEmpty())
                throw new IllegalArgumentException("Invalid resident snapshot");
            this.id = id;
            this.actor = Objects.requireNonNull(actor);
            this.activity = NpcAgent.clean(activity);
            this.mood = Objects.requireNonNull(mood);
            this.distance = distance;
            this.allowed = Collections.unmodifiableSet(allowed.clone());
            this.previousDailyChoice = previousDailyChoice != null && previousDailyChoice.daily ? previousDailyChoice : null;
        }
    }

    static final class Decision {
        final int id;
        final Action action;
        final String line;

        Decision(int id, Action action, String line) {
            this.id = id;
            this.action = action;
            this.line = line;
        }
    }

    static boolean validBatch(List<Resident> residents) {
        if (residents == null || residents.isEmpty() || residents.size() > MAX_BATCH) return false;
        Set<Integer> ids = new HashSet<>();
        for (Resident resident : residents) {
            if (resident == null || !ids.add(resident.id)) return false;
        }
        return true;
    }

    private NpcAgency() {}
}
